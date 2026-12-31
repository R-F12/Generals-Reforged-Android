/*
 * StartupSplashView for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;


/**
 * The launcher's opening, drawn over the engine's surface while the game initialises.
 *
 * <p>SDL is given a black window and presents nothing until the engine has initialised and its load
 * screen draws, so the player otherwise stares at black for the whole start-up.  This view stands in
 * for that black with the same picture the launcher opens on - the ruler grid over two slow blue
 * lights, frame A round the screen, the radar turning behind the winged shield, ZERO HOUR and
 * REFORGED under it, the sweep for "working", the credit line and the version in the corner - so the
 * application opens one way and a start of the game is the same greeting rather than a placeholder.
 *
 * <p>The picture is {@code SplashIntro.kt}'s, and so are its numbers: the palette, the unit that
 * makes the screen 460.8 of them tall, every offset, and the two periods the radar and the sweep
 * turn on.  They are duplicated here because the game's activity is SDL's surface and not a Compose
 * host, and putting a Compose runtime in the window the engine is about to take would cost the
 * start-up it is meant to cover.  The two files have to be changed together.
 *
 * <p>Nothing here ends on its own: the launcher's opening is held for a second and a half because
 * the launcher is ready underneath it, while this one is held until {@link StartupHandoff} says the
 * engine's own load bar is on the display.  It is attached by {@code NativeActivity} and
 * {@link #dismiss()}ed - a short crossfade - at that moment, or after the hand-off's grace when a
 * session never shows a load screen.
 *
 * <p>It is a plain {@link View}, like the touch overlays: {@code addContentView} puts it above SDL's
 * surface, the elevation keeps it above the shortcut buttons, and it consumes touches so a tap on
 * black does nothing until the game is ready.  One clock drives every moving part, and the shaders,
 * the type and the geometry are built once in {@link #onSizeChanged}.
 */
final class StartupSplashView extends View {

    /** The picture's ground, and the window's colour before SDL's surface exists. */
    static final int BACKGROUND = 0xFF06080E;

    private static final int GROUND = BACKGROUND;
    private static final int FRAME = 0xFF2F37A8;
    private static final int EDGE_LIT = 0xFF00E3FF;
    private static final int ACTIVE = 0xFFBAFF0C;
    private static final int MUTED = 0xFFA4AABE;
    private static final int SOFT = 0xFFD6DAE4;

    /** The original scales everything from the screen's height: 460.8 of its units fill it. */
    private static final float UNITS_PER_SCREEN = 460.8f;

    private static final float LOGO_HEIGHT = 150f;
    private static final float RADAR_RADIUS = 115f;
    private static final float NAME_SIZE = 34f;
    private static final float TAG_SIZE = 15f;
    private static final float SWEEP_WIDTH = 220f;
    private static final float FRAME_INSET = 10f;
    private static final float BODY_SIZE = 16f;
    private static final float SMALL_SIZE = 13f;
    private static final float INSET = 36f;

    /** What the picture keeps clear of frame A, in the same units. */
    private static final float SIDE_MARGIN = FRAME_INSET + 8f;

    private static final long SWEEP_PERIOD_MILLIS = 1600L;
    private static final long RADAR_PERIOD_MILLIS = 4000L;

    /** The emblem inside the icon: the original's crop of a 432px master, and the master's size. */
    private static final float LOGO_SOURCE = 432f;
    private static final int LOGO_LEFT = 95;
    private static final int LOGO_TOP = 100;
    private static final int LOGO_RIGHT = 337;
    private static final int LOGO_BOTTOM = 332;

    /** How long the opening takes to get out of the way once the engine has its picture up. */
    private static final long HANDOFF_MS = 220L;

    /**
     * The opening's own frame interval: 30 a second rather than 60.
     *
     * <p>The engine is initialising on this device while the picture is up - on a first run it is
     * copying and unpacking its data - and a greeting must not take the frames it needs.  The radar
     * turns once in four seconds and the sweep crosses in 1.6, so thirty frames of them look the
     * same as sixty.
     */
    private static final long FRAME_MILLIS = 33L;

    /** One of the two slow blue lights: radius share, drift, and the colour of its core. */
    private static final class Light {
        final float radius;
        final float centreX;
        final float centreY;
        final float driftX;
        final float driftY;
        final float speedX;
        final float speedY;
        final float phase;
        final int colour;
        final float coreAlpha;

        Light(float radius, float centreX, float centreY, float driftX, float driftY,
              float speedX, float speedY, float phase, int colour, float coreAlpha) {
            this.radius = radius;
            this.centreX = centreX;
            this.centreY = centreY;
            this.driftX = driftX;
            this.driftY = driftY;
            this.speedX = speedX;
            this.speedY = speedY;
            this.phase = phase;
            this.colour = colour;
            this.coreAlpha = coreAlpha;
        }
    }

    private static final Light[] LIGHTS = {
            new Light(0.50f, 0.25f, 0.35f, 0.10f, 0.10f, 0.08f, 0.11f, 0.0f, 0xFF2534FF, 0x30 / 255f),
            new Light(0.45f, 0.78f, 0.65f, 0.10f, 0.12f, 0.09f, 0.07f, 2.1f, 0xFF2F37A8, 0x40 / 255f),
    };

    /** The radar's blips: angle in degrees, distance as a share of the radar's radius. */
    private static final float[][] BLIPS = {
            {35f, 0.72f}, {118f, 0.48f}, {200f, 0.86f}, {255f, 0.35f}, {320f, 0.62f},
    };

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint namePaint = textPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = textPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = textPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint smallPaint = textPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    private final RadialGradient[] lightShaders = new RadialGradient[LIGHTS.length];
    private RadialGradient vignetteShader;
    private RadialGradient radarGlowShader;
    private SweepGradient radarSweepShader;

    private final Rect logoSource = new Rect();
    private final RectF logoDestination = new RectF();

    private Bitmap logo;
    private boolean logoLoaded;
    private String name = "";
    private String tag = "";
    private String line = "";
    private String version = "";

    private float width;
    private float height;
    private float unit;
    private float logoTop;
    private float logoHeight;
    private float radarCentreX;
    private float radarCentreY;
    private float nameBase;
    private float sweepTop;
    private float sweepHalf;

    private long startedAt;
    private boolean dismissing;
    private boolean animating;

    private StartupSplashView(Context context) {
        super(context);
        strokePaint.setStyle(Paint.Style.STROKE);
        setClickable(true);
        setFocusable(false);
    }

    /** Builds the opening and puts it above everything on the game's surface. */
    static StartupSplashView attach(Activity activity) {
        StartupSplashView splash = new StartupSplashView(activity);
        activity.addContentView(splash, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        splash.bringToFront();
        splash.setElevation(2000f);
        return splash;
    }

    /** Crossfades the opening away and removes it; safe to call more than once. */
    void dismiss() {
        if (dismissing) {
            return;
        }
        dismissing = true;
        animating = false;
        if (getParent() == null) {
            return;
        }
        animate().alpha(0f).setDuration(HANDOFF_MS).withEndAction(this::detach).start();
    }

    private void detach() {
        ViewParent parent = getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(this);
        }
    }

    private static Paint textPaint(int flags) {
        Paint paint = new Paint(flags);
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        return paint;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Context context = getContext();
        name = context.getString(R.string.splash_name);
        tag = context.getString(R.string.splash_tag);
        line = context.getString(R.string.splash_powered_by);
        version = "v" + BuildConfig.VERSION_NAME;
        namePaint.setColor(Color.WHITE);
        namePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        namePaint.setLetterSpacing(0.14f);
        tagPaint.setColor(ACTIVE);
        tagPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        tagPaint.setLetterSpacing(0.6f);
        bodyPaint.setColor(SOFT);
        bodyPaint.setLetterSpacing(0.04f);
        smallPaint.setColor(MUTED);
        loadLogo();
        startedAt = SystemClock.uptimeMillis();
        // The opening is nothing but movement, so a device with animations turned off gets one
        // frame of it - the same rule the launcher's own opening follows.
        animating = ValueAnimator.areAnimatorsEnabled();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        animating = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        layout(width, height);
    }

    /**
     * Fits the picture to the window and builds everything that does not move: the unit, the two
     * light gradients, the vignette, the radar's glow and sweep, and the baselines.
     *
     * <p>The unit comes from the height alone in the original, which is right for the landscape
     * phone it was written for and cuts the picture in half on a portrait one.  As in
     * {@code SplashIntro.kt}, the height rule stands wherever the picture fits and the unit is
     * narrowed only by as much as the widest thing in it needs - the radar, the sweep, or a line of
     * the wordmark in the launcher's own language.
     */
    private void layout(int viewWidth, int viewHeight) {
        if (viewWidth <= 0 || viewHeight <= 0) {
            return;
        }
        width = viewWidth;
        height = viewHeight;
        unit = fitUnit(width, height);

        logoHeight = LOGO_HEIGHT * unit;
        logoTop = height * 0.40f - logoHeight * 0.72f;
        radarCentreX = width / 2f;
        radarCentreY = logoTop + logoHeight / 2f;
        nameBase = logoTop + logoHeight + 70 * unit;
        sweepTop = nameBase + 52 * unit;
        sweepHalf = SWEEP_WIDTH * unit / 2f;

        final float radarRadius = RADAR_RADIUS * unit;
        final float half = Math.max(width, height);
        for (int i = 0; i < LIGHTS.length; i++) {
            final Light light = LIGHTS[i];
            lightShaders[i] = new RadialGradient(0f, 0f, light.radius * half,
                    new int[]{withAlpha(light.colour, light.coreAlpha),
                            withAlpha(light.colour, 0x40 / 255f), Color.TRANSPARENT},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        vignetteShader = new RadialGradient(radarCentreX, height / 2f, half * 0.62f,
                new int[]{Color.TRANSPARENT, Color.TRANSPARENT, 0xD0000000},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        radarGlowShader = new RadialGradient(radarCentreX, radarCentreY, radarRadius,
                new int[]{0x3000E3FF, 0x0C00E3FF, Color.TRANSPARENT},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        radarSweepShader = new SweepGradient(radarCentreX, radarCentreY,
                new int[]{0x0000E3FF, 0x0000E3FF, 0x7800E3FF},
                new float[]{0f, 0.7f, 1f});

        namePaint.setTextSize(NAME_SIZE * unit);
        tagPaint.setTextSize(TAG_SIZE * unit);
        bodyPaint.setTextSize(BODY_SIZE * unit);
        smallPaint.setTextSize(SMALL_SIZE * unit);

        updateLogoGeometry();
        invalidate();
    }

    /** The unit the picture is drawn in, narrowed when the window is too narrow for it. */
    private float fitUnit(float viewWidth, float viewHeight) {
        float fitted = viewHeight / UNITS_PER_SCREEN;
        float widest = Math.max(2 * RADAR_RADIUS, SWEEP_WIDTH);
        widest = Math.max(widest, lineWidth(name, NAME_SIZE, 0.14f, namePaint, fitted));
        widest = Math.max(widest, lineWidth(tag, TAG_SIZE, 0.6f, tagPaint, fitted));
        widest = Math.max(widest, lineWidth(line, BODY_SIZE, 0.04f, bodyPaint, fitted));
        final float usable = viewWidth / fitted - 2 * SIDE_MARGIN;
        return widest <= usable || usable <= 0f ? fitted : fitted * (usable / widest);
    }

    /** How wide [text] is in units of the picture when it is drawn at [sizeUnits]. */
    private float lineWidth(String text, float sizeUnits, float spacing, Paint paint, float u) {
        final float was = paint.getTextSize();
        final float wasSpacing = paint.getLetterSpacing();
        paint.setTextSize(sizeUnits * u);
        paint.setLetterSpacing(spacing);
        final float measured = paint.measureText(text) / u;
        paint.setTextSize(was);
        paint.setLetterSpacing(wasSpacing);
        return measured;
    }

    /**
     * The emblem the radar turns behind, cropped to the mark itself as the original crops it.
     *
     * <p>A build whose decoder refuses the icon gets the radar and the wordmark rather than a crash
     * on the first frame of a start.
     */
    private void loadLogo() {
        if (logoLoaded) {
            return;
        }
        logoLoaded = true;
        try {
            final ImageDecoder.Source source = ImageDecoder.createSource(
                    getResources(), R.drawable.ic_launcher_foreground);
            logo = ImageDecoder.decodeBitmap(source, (decoder, info, src) ->
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
        } catch (Exception | OutOfMemoryError e) {
            logo = null;
        }
    }

    /** The crop of the decoded icon, in the destination the picture puts it in. */
    private void updateLogoGeometry() {
        if (logo == null || logo.getWidth() <= 0) {
            return;
        }
        final float scale = logo.getWidth() / LOGO_SOURCE;
        logoSource.set(
                Math.round(LOGO_LEFT * scale),
                Math.round(LOGO_TOP * scale),
                Math.round(LOGO_RIGHT * scale),
                Math.round(LOGO_BOTTOM * scale));
        final float logoWidth = logoHeight * logoSource.width() / logoSource.height();
        logoDestination.set(
                radarCentreX - logoWidth / 2f,
                logoTop,
                radarCentreX + logoWidth / 2f,
                logoTop + logoHeight);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // A tap on the opening does nothing: it is over a game that is not ready for one yet, and
        // swallowing it is what keeps it from reaching SDL's surface.
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (width <= 0 || height <= 0) {
            return;
        }
        final long timeMillis = SystemClock.uptimeMillis() - startedAt;
        drawSplash(canvas, timeMillis);
        if (animating) {
            postInvalidateDelayed(FRAME_MILLIS);
        }
    }

    /**
     * One frame of the opening, in the original's order and with the original's numbers.
     *
     * <p>Drawn in a canvas rather than composed out of views because that is what the original
     * does: the layout is the offsets of one picture, and the radar, the grid and the sweep are
     * drawing, not views.
     */
    private void drawSplash(Canvas canvas, long timeMillis) {
        final float seconds = timeMillis / 1000f;
        final float cx = width / 2f;

        canvas.drawColor(GROUND);

        // Two lights, each drifting on its own slow circle.
        for (int i = 0; i < LIGHTS.length; i++) {
            final Light light = LIGHTS[i];
            final float x = width * (light.centreX + light.driftX
                    * (float) Math.sin(seconds * light.speedX * 2 * Math.PI / 4 + light.phase));
            final float y = height * (light.centreY + light.driftY
                    * (float) Math.cos(seconds * light.speedY * 2 * Math.PI / 4 + light.phase));
            final float radius = light.radius * Math.max(width, height);
            fillPaint.setShader(lightShaders[i]);
            canvas.save();
            canvas.translate(x, y);
            canvas.drawCircle(0f, 0f, radius, fillPaint);
            canvas.restore();
            fillPaint.setShader(null);
        }

        // The backdrop's ruler grid, every fifth line stronger.
        fillPaint.setShader(null);
        final float step = 10f * unit;
        int index = 0;
        for (float x = 0f; x < width; x += step) {
            fillPaint.setColor(withAlpha(FRAME, (index % 5 == 0 ? 0x22 : 0x10) / 255f));
            canvas.drawRect(x, 0f, x + 1f, height, fillPaint);
            index++;
        }
        index = 0;
        for (float y = 0f; y < height; y += step) {
            fillPaint.setColor(withAlpha(FRAME, (index % 5 == 0 ? 0x22 : 0x10) / 255f));
            canvas.drawRect(0f, y, width, y + 1f, fillPaint);
            index++;
        }

        fillPaint.setShader(vignetteShader);
        canvas.drawRect(0f, 0f, width, height, fillPaint);
        fillPaint.setShader(null);

        drawFrame(canvas);
        drawRadar(canvas, timeMillis);

        if (logo != null && !logoDestination.isEmpty()) {
            canvas.drawBitmap(logo, logoSource, logoDestination, imagePaint);
        }

        drawCentred(canvas, name, namePaint, cx, nameBase);
        drawCentred(canvas, tag, tagPaint, cx, nameBase + 26 * unit);

        final float bar = Math.max(2f, 2 * unit);
        fillPaint.setColor(withAlpha(FRAME, 0x80 / 255f));
        canvas.drawRect(cx - sweepHalf, sweepTop, cx + sweepHalf, sweepTop + bar, fillPaint);
        final float phase = (timeMillis % SWEEP_PERIOD_MILLIS) / (float) SWEEP_PERIOD_MILLIS;
        final float eased = (1 - (float) Math.cos(phase * Math.PI)) / 2f;
        final float segment = sweepHalf * 0.6f;
        final float from = Math.max(cx - sweepHalf,
                cx - sweepHalf - segment + eased * (2 * sweepHalf + segment));
        final float to = Math.min(cx + sweepHalf, from + segment);
        fillPaint.setColor(EDGE_LIT);
        canvas.drawRect(from, sweepTop, Math.max(from, to), sweepTop + bar, fillPaint);

        drawCentred(canvas, line, bodyPaint, cx, sweepTop + 32 * unit);
        canvas.drawText(version, INSET * unit, height - 24 * unit, smallPaint);
    }

    /** Frame A round the whole screen, with the two lit edges the original lights. */
    private void drawFrame(Canvas canvas) {
        final float m = FRAME_INSET * unit;
        final float line = Math.max(2f, unit);
        strokePaint.setStrokeWidth(line);
        strokePaint.setColor(FRAME);
        canvas.drawRect(m, m, width - m, height - m, strokePaint);
        strokePaint.setColor(0x802534FF);
        canvas.drawRect(m + 4 * unit, m + 4 * unit,
                width - m - 4 * unit, height - m - 4 * unit, strokePaint);
        fillPaint.setColor(EDGE_LIT);
        canvas.drawRect(m + 20 * unit, m - unit, m + 105 * unit, m + unit, fillPaint);
        canvas.drawRect(width - m - 105 * unit, height - m - unit,
                width - m - 20 * unit, height - m + unit, fillPaint);
    }

    /** Rings and a cross on a faint cyan glow, the beam turning clockwise, each blip lit as it passes. */
    private void drawRadar(Canvas canvas, long timeMillis) {
        final float radius = RADAR_RADIUS * unit;
        final float line = Math.max(2f, unit);
        final float turn = (timeMillis % RADAR_PERIOD_MILLIS) * 360f / RADAR_PERIOD_MILLIS;

        fillPaint.setShader(radarGlowShader);
        canvas.drawCircle(radarCentreX, radarCentreY, radius, fillPaint);
        fillPaint.setShader(null);

        strokePaint.setStrokeWidth(line);
        for (int ring = 1; ring <= 3; ring++) {
            strokePaint.setColor(withAlpha(FRAME, (ring == 3 ? 0xA0 : 0x60) / 255f));
            canvas.drawCircle(radarCentreX, radarCentreY, radius * ring / 3f, strokePaint);
        }
        final int faint = withAlpha(FRAME, 0x40 / 255f);
        strokePaint.setColor(faint);
        canvas.drawLine(radarCentreX - radius, radarCentreY, radarCentreX + radius, radarCentreY,
                strokePaint);
        canvas.drawLine(radarCentreX, radarCentreY - radius, radarCentreX, radarCentreY + radius,
                strokePaint);

        canvas.save();
        canvas.rotate(turn, radarCentreX, radarCentreY);
        fillPaint.setShader(radarSweepShader);
        canvas.drawCircle(radarCentreX, radarCentreY, radius, fillPaint);
        fillPaint.setShader(null);
        strokePaint.setColor(0xC000E3FF);
        canvas.drawLine(radarCentreX, radarCentreY, radarCentreX + radius, radarCentreY,
                strokePaint);
        canvas.restore();

        for (float[] blip : BLIPS) {
            final float since = (turn - blip[0] + 360f) % 360f;
            if (since >= 240f) {
                continue;
            }
            final double angle = blip[0] / 180f * Math.PI;
            fillPaint.setColor(withAlpha(EDGE_LIT, 1f - since / 240f));
            canvas.drawCircle(
                    radarCentreX + (float) Math.cos(angle) * blip[1] * radius,
                    radarCentreY + (float) Math.sin(angle) * blip[1] * radius,
                    3 * unit, fillPaint);
        }
    }

    /** A line of the wordmark, centred on [x] and sitting on [baseline]. */
    private void drawCentred(Canvas canvas, String text, Paint paint, float x, float baseline) {
        canvas.drawText(text, x - paint.measureText(text) / 2f, baseline, paint);
    }

    /** [colour] with its alpha replaced by [alpha]. */
    private static int withAlpha(int colour, float alpha) {
        final int a = Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f);
        return (colour & 0x00FFFFFF) | (a << 24);
    }
}
