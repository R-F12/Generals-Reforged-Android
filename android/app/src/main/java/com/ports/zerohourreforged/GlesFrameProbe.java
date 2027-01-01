/*
 * GlesFrameProbe for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Locale;

/**
 * The OpenGL ES half of the launcher's frame test: what the GPU is, and how long a frame takes.
 *
 * <p>It needs no engine and no window. An EGL pbuffer surface is enough for a context, and the frames
 * are drawn into a framebuffer object of their own, 720p, with one full-screen triangle - so the
 * number the report carries is real rasterisation and memory traffic, not the cost of an empty
 * submission. Everything happens offscreen and is torn down before this returns: no window is
 * created, nothing is presented, and the game's later use of the driver cannot see it.
 *
 * <p>This is what makes the System page's renderer test meaningful in a lightweight test APK, where
 * the engine's own probe - {@code SDL_main} inside {@code libgenerals.so} - has no library to run.
 * The Vulkan half is {@link NativeVulkanProbe#frameTest(int)}; both answer in the format
 * {@link GraphicsFrameReport} defines, so the page shows the same thing either way.
 *
 * <p>{@link EglGpuProbe} opens the same kind of offscreen context, but for a different question and
 * a different lifetime: it reads the three driver strings, destroys the context and caches the
 * answer for the process, while this one has to keep its context current for the frames it draws and
 * is torn down at the end of each test. Sharing that setup would give one of the two the other's
 * lifetime, so the twenty lines are repeated rather than the contracts merged.
 *
 * <p>Never throws: a driver that refuses a context, a shader or a draw answers with a report that
 * names the stage, which the page prints verbatim.
 */
final class GlesFrameProbe {

    private static final String TAG = "ZH.FrameProbe";

    /** 720p, the size the game draws at on this port's phones. */
    static final int WIDTH = 1280;
    static final int HEIGHT = 720;
    static final int DEFAULT_FRAMES = 120;
    static final int MAX_FRAMES = 600;

    private static final String VERTEX_SHADER =
            "attribute vec2 position;\n"
            + "varying vec2 uv;\n"
            + "void main() {\n"
            + "    uv = position * 0.5 + 0.5;\n"
            + "    gl_Position = vec4(position, 0.0, 1.0);\n"
            + "}\n";

    private static final String FRAGMENT_SHADER =
            "precision mediump float;\n"
            + "varying vec2 uv;\n"
            + "void main() {\n"
            + "    gl_FragColor = vec4(uv, 0.5 + 0.5 * sin(uv.x * 8.0), 1.0);\n"
            + "}\n";

    private GlesFrameProbe() {
    }

    /** One way the probe can stop, named so the report can say where. */
    private static final class ProbeFailure extends Exception {
        final String stage;

        ProbeFailure(String stage, String message) {
            super(message);
            this.stage = stage;
        }
    }

    // --- EGL objects, held so one teardown path releases whatever was created -------------------

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private int program;
    private int texture;
    private int framebuffer;
    /** The time every frame took together, and the slowest one, both in nanoseconds. */
    private long totalNanos;
    private long worstNanos;

    /** Runs the test on the calling thread and returns its report. Never throws. */
    static String run(int frames) {
        final GlesFrameProbe probe = new GlesFrameProbe();
        try {
            return probe.runFrames(clamp(frames));
        } catch (ProbeFailure failure) {
            Log.w(TAG, "GLES frame test stopped at " + failure.stage + ": " + failure.getMessage());
            return GraphicsFrameReport.failed(GraphicsBackendValue.GLES, failure.stage,
                    failure.getMessage());
        } catch (Throwable t) {
            // A driver that throws out of EGL, or a JNI stub on a host build, must still produce a
            // report: "the test could not run" is a result, an exception is not.
            Log.w(TAG, "GLES frame test threw", t);
            return GraphicsFrameReport.failed(GraphicsBackendValue.GLES, "run the probe", describe(t));
        } finally {
            probe.teardown();
        }
    }

    private static int clamp(int frames) {
        if (frames <= 0) {
            return DEFAULT_FRAMES;
        }
        return Math.min(frames, MAX_FRAMES);
    }

    private String runFrames(int frames) throws ProbeFailure {
        openContext();
        final String renderer = GLES20.glGetString(GLES20.GL_RENDERER);
        final String vendor = GLES20.glGetString(GLES20.GL_VENDOR);
        final String version = GLES20.glGetString(GLES20.GL_VERSION);
        if (renderer == null || renderer.trim().isEmpty()) {
            throw new ProbeFailure("read the device", "the driver reported no GL_RENDERER");
        }
        createTarget();
        createProgram();
        drawAndTime(frames);
        final String driver = (version == null ? "OpenGL ES" : version)
                + (vendor == null ? "" : " · " + vendor);
        return GraphicsFrameReport.passed(GraphicsBackendValue.GLES, renderer, driver,
                WIDTH, HEIGHT, frames, totalNanos, worstNanos,
                "record, draw and finish per frame, offscreen 720p triangle, no presentation");
    }

    /** A pbuffer is only there because a context needs a surface; nothing is ever presented to it. */
    private void openContext() throws ProbeFailure {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == null || display == EGL14.EGL_NO_DISPLAY) {
            throw new ProbeFailure("open the display", "eglGetDisplay returned no display");
        }
        final int[] version = new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            throw new ProbeFailure("initialise EGL", "eglInitialize failed: " + eglError());
        }
        final int[] attributes = {
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
        };
        final EGLConfig[] configs = new EGLConfig[1];
        final int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] < 1) {
            throw new ProbeFailure("choose a configuration",
                    "no ES 2.0 pbuffer configuration: " + eglError());
        }
        final int[] surfaceAttributes = {
                EGL14.EGL_WIDTH, 16,
                EGL14.EGL_HEIGHT, 16,
                EGL14.EGL_NONE,
        };
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], surfaceAttributes, 0);
        if (surface == null || surface == EGL14.EGL_NO_SURFACE) {
            throw new ProbeFailure("create the surface", "eglCreatePbufferSurface failed: "
                    + eglError());
        }
        final int[] contextAttributes = {
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE,
        };
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                contextAttributes, 0);
        if (context == null || context == EGL14.EGL_NO_CONTEXT) {
            throw new ProbeFailure("create the context", "eglCreateContext failed: " + eglError());
        }
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
            throw new ProbeFailure("make the context current", "eglMakeCurrent failed: "
                    + eglError());
        }
    }

    /** The framebuffer the frames are drawn into: a 720p texture, never the default surface. */
    private void createTarget() throws ProbeFailure {
        final int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        texture = textures[0];
        if (texture == 0) {
            throw new ProbeFailure("create the target", "glGenTextures returned no texture");
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, WIDTH, HEIGHT, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);

        final int[] framebuffers = new int[1];
        GLES20.glGenFramebuffers(1, framebuffers, 0);
        framebuffer = framebuffers[0];
        if (framebuffer == 0) {
            throw new ProbeFailure("create the target", "glGenFramebuffers returned no framebuffer");
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, texture, 0);
        final int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            throw new ProbeFailure("create the target",
                    "the framebuffer is incomplete: 0x" + Integer.toHexString(status));
        }
    }

    private void createProgram() throws ProbeFailure {
        final int vertex = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        final int fragment = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        program = GLES20.glCreateProgram();
        if (program == 0) {
            throw new ProbeFailure("create the program", "glCreateProgram returned no program");
        }
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        final int[] linked = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
        if (linked[0] == 0) {
            throw new ProbeFailure("link the program",
                    "glLinkProgram failed: " + GLES20.glGetProgramInfoLog(program));
        }
        // The shaders are part of the program now; deleting them frees the objects, not the code.
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
    }

    private static int compile(int type, String source) throws ProbeFailure {
        final int shader = GLES20.glCreateShader(type);
        if (shader == 0) {
            throw new ProbeFailure("compile a shader", "glCreateShader returned no shader");
        }
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        final int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            final String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new ProbeFailure("compile a shader", "glCompileShader failed: " + log);
        }
        return shader;
    }

    /** Draws {@code frames} frames, waiting for each one so the time is the frame's own. */
    private void drawAndTime(int frames) throws ProbeFailure {
        // One triangle covering the viewport: three vertices, no index buffer, nothing to upload
        // per frame.
        final float[] vertices = {
                -1.0f, -1.0f,
                3.0f, -1.0f,
                -1.0f, 3.0f,
        };
        final FloatBuffer buffer = ByteBuffer.allocateDirect(vertices.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(vertices);
        buffer.position(0);

        GLES20.glViewport(0, 0, WIDTH, HEIGHT);
        GLES20.glUseProgram(program);
        final int location = GLES20.glGetAttribLocation(program, "position");
        if (location < 0) {
            throw new ProbeFailure("draw a frame", "the program has no position attribute");
        }
        GLES20.glEnableVertexAttribArray(location);
        GLES20.glVertexAttribPointer(location, 2, GLES20.GL_FLOAT, false, 0, buffer);

        totalNanos = 0L;
        worstNanos = 0L;
        for (int frame = 0; frame < frames; frame++) {
            final long started = System.nanoTime();
            GLES20.glClearColor(0.1f, 0.2f, 0.3f, 1.0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
            // glFinish, not a queue flush: without it the loop would time the command buffer.
            GLES20.glFinish();
            final long elapsed = System.nanoTime() - started;
            totalNanos += elapsed;
            if (elapsed > worstNanos) {
                worstNanos = elapsed;
            }
        }

        final int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) {
            throw new ProbeFailure("draw a frame", "glGetError: 0x" + Integer.toHexString(error));
        }

        // One pixel back from the middle of the frame: a pass means something was rasterised into
        // the target, not only that the calls returned.
        final ByteBuffer pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
        GLES20.glReadPixels(WIDTH / 2, HEIGHT / 2, 1, 1, GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE, pixel);
        final int red = pixel.get(0) & 0xff;
        final int green = pixel.get(1) & 0xff;
        final int blue = pixel.get(2) & 0xff;
        if (red == 0 && green == 0 && blue == 0) {
            throw new ProbeFailure("read the frame",
                    "the drawn frame is empty (the centre pixel is black)");
        }
    }

    /** Releases everything, whatever happened: a leaked EGL context outlives the launcher. */
    private void teardown() {
        try {
            if (program != 0) {
                GLES20.glDeleteProgram(program);
                program = 0;
            }
            if (framebuffer != 0) {
                final int[] framebuffers = { framebuffer };
                GLES20.glDeleteFramebuffers(1, framebuffers, 0);
                framebuffer = 0;
            }
            if (texture != 0) {
                final int[] textures = { texture };
                GLES20.glDeleteTextures(1, textures, 0);
                texture = 0;
            }
        } catch (Throwable t) {
            Log.w(TAG, "GLES frame test: could not delete the GL objects", t);
        }
        try {
            if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT);
                if (surface != null && surface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(display, surface);
                }
                if (context != null && context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(display, context);
                }
                EGL14.eglTerminate(display);
            }
        } catch (Throwable t) {
            Log.w(TAG, "GLES frame test: could not release the EGL objects", t);
        }
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        surface = EGL14.EGL_NO_SURFACE;
    }

    /** The last EGL error, as a name: EGL_BAD_CONFIG reads better in a report than "12294". */
    private static String eglError() {
        final int error = EGL14.eglGetError();
        final int[] known = {
                EGL14.EGL_SUCCESS, EGL14.EGL_NOT_INITIALIZED, EGL14.EGL_BAD_ACCESS,
                EGL14.EGL_BAD_ALLOC, EGL14.EGL_BAD_ATTRIBUTE, EGL14.EGL_BAD_CONTEXT,
                EGL14.EGL_BAD_CONFIG, EGL14.EGL_BAD_CURRENT_SURFACE, EGL14.EGL_BAD_DISPLAY,
                EGL14.EGL_BAD_SURFACE, EGL14.EGL_BAD_MATCH, EGL14.EGL_BAD_PARAMETER,
                EGL14.EGL_BAD_NATIVE_PIXMAP, EGL14.EGL_BAD_NATIVE_WINDOW, EGL14.EGL_CONTEXT_LOST,
        };
        final String[] names = {
                "EGL_SUCCESS", "EGL_NOT_INITIALIZED", "EGL_BAD_ACCESS", "EGL_BAD_ALLOC",
                "EGL_BAD_ATTRIBUTE", "EGL_BAD_CONTEXT", "EGL_BAD_CONFIG", "EGL_BAD_CURRENT_SURFACE",
                "EGL_BAD_DISPLAY", "EGL_BAD_SURFACE", "EGL_BAD_MATCH", "EGL_BAD_PARAMETER",
                "EGL_BAD_NATIVE_PIXMAP", "EGL_BAD_NATIVE_WINDOW", "EGL_CONTEXT_LOST",
        };
        for (int i = 0; i < known.length; i++) {
            if (known[i] == error) {
                return names[i];
            }
        }
        return String.format(Locale.ROOT, "0x%04x", error);
    }

    private static String describe(Throwable t) {
        final String message = t.getMessage();
        final String type = t.getClass().getSimpleName();
        return message == null || message.trim().isEmpty() ? type : type + ": " + message;
    }
}
