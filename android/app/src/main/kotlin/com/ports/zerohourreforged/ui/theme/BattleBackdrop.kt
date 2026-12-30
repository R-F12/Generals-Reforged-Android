/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package com.ports.zerohourreforged.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RawRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ports.zerohourreforged.R

/**
 * The battle footage behind the launcher: the site's own hero loop, played the way the reference
 * launcher plays its menu battle.
 *
 * <p>Three layers, in the reference's order: the battle footage, muted and looped and cropped to
 * fill the screen; a dark wash that keeps the launcher's text at its contrast; and the reference's
 * ruler grid and corner frame drawn over it. The content is composed above all three, so nothing
 * here can move a control.
 *
 * <p>The footage is the site's own hero loop - `https://zerohour.gg/media/hero/morph-1920.webm`,
 * where the new engine's screenshots cut into one another through a watercolour tear - and it ships
 * as two cuts, because one shape cannot fit both windows this launcher is shown in: the site's
 * 1920-wide master is 16:9, a phone's window is 9:20, and playing one in the other keeps a quarter
 * of the frame and stretches it across the screen.
 *
 * <p>`res/raw/battle_portrait.webm` is 720x1600, the 9:20 crop of that master, panned slowly left and
 * right over each loop (a sine, so the loop point is a seamless continuation in position and in
 * speed); the phone stands the launcher upright, and this is the cut it plays. `res/raw/battle_landscape.webm` is the
 * site's file unchanged at 1280x720, which is what a window wider than tall plays - the game hands
 * the launcher back sideways, and a portrait cut would show the middle fifth of it there.
 *
 * <p>The site's own encode is still shipped for the wide window rather than re-encoded: its VP9
 * beats an H.264 re-encode of the same frames (5.9 MB at CRF 30, 4.4 MB even at 960x540), because
 * the grain the morph is made of costs more than the encoder saves. The portrait cut does pay that
 * cost, at 5.1 MB, and pays it for shape rather than for pixels: 720x1600 is a heavier frame than
 * 1280x720, but the upright window crops none of it and upscales it 1.5x, where the site's cut could
 * only be cropped to its middle quarter and upscaled 3.3x. `object-fit: cover` still fills any
 * window whose shape is neither, which is what keeps a tablet and a split screen correct.
 *
 * <p>The wash is what makes the port safe rather than a copy: the footage is bright in places, and
 * `WcagContrastTest` pins the palette against the ground. With the wash at [SCRIM_TOP] to
 * [SCRIM_BOTTOM] and the content's own ground at [CONTENT_ALPHA], even a white frame composites to
 * a surface dark enough for every text pair the theme ships. In the light mode the wash is white
 * instead, and the same composite argument holds against a pure black frame.
 *
 * @param dark which wash to draw: black under the dark scheme, white under the light one. The frame
 *   and the grid are the reference's blue in both, which reads on either ground.
 */
@Composable
internal fun BattleBackdrop(dark: Boolean, modifier: Modifier = Modifier) {
    val wash = if (dark) Color.Black else Color.White
    val washTop = if (dark) SCRIM_TOP else LIGHT_SCRIM_TOP
    val washBottom = if (dark) SCRIM_BOTTOM else LIGHT_SCRIM_BOTTOM
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(if (dark) BrandPalette.BattleGround else BrandPalette.BattleLightGround)),
    ) {
        // A preview has no media stack and no surface; it draws the ground, the wash and the grid.
        if (!LocalInspectionMode.current) {
            BattleFootage(modifier = Modifier.fillMaxSize())
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            wash.copy(alpha = washTop),
                            wash.copy(alpha = washBottom),
                        ),
                    ),
                ),
        )
        BattleGrid(modifier = Modifier.fillMaxSize())
    }
}

/**
 * The wash over the footage at the top of the screen; the content sits on this in the header.
 *
 * <p>This is the reference's arrangement with the numbers this palette needs: the reference dims
 * the frame and lets the menu be a thin sheet over it, which is why its footage reads as footage
 * rather than as a wallpaper behind a solid page.
 */
internal const val SCRIM_TOP = 0.70f

/** The wash at the bottom, where the bottom bar sits. */
internal const val SCRIM_BOTTOM = 0.80f

/**
 * The same two stops in the light mode, where the wash is white.
 *
 * <p>Stronger than the dark pair because a light ground over a photograph is the harder case: the
 * pale surface has to stay pale enough for its dark text, so the wash does more of the work.
 */
internal const val LIGHT_SCRIM_TOP = 0.78f
internal const val LIGHT_SCRIM_BOTTOM = 0.85f

/**
 * The alpha of the content's own ground over the washed footage.
 *
 * <p>Nearly nothing, on purpose: the footage is what the finish is for, and the wash above already
 * carries the contrast.  Not zero: a trace of the ground keeps a bright frame from changing the
 * page's colour from one frame to the next, and keeps the composite the contrast proof describes
 * exactly what is drawn.  A pure white frame under [SCRIM_TOP] still clears 4.5:1 for every text
 * pair the palette pins.
 */
internal const val CONTENT_ALPHA = 0.22f

/** The reference's ruler grid, in its units: one u is the screen height / 460.8. */
private const val UNITS = 460.8f

/** The grid's step and the frame's inset, in the reference's units. */
private const val GRID_STEP = 10f
private const val FRAME_INSET = 10f

/** The lit corner bar's length and its distance from the frame's corner, in the reference's units. */
private const val CORNER_LENGTH = 85f
private const val CORNER_OFFSET = 20f

/**
 * The near-black ground's faint ruler grid and its double blue frame, every fifth line stronger,
 * with the lit cyan stroke the reference puts at the top-left and bottom-right of the frame.
 *
 * <p>Drawn in the reference's own units rather than in dp: the lines are a texture at any size, and
 * tying them to the screen's height is what keeps the density the same on a phone and a tablet.
 */
@Composable
private fun BattleGrid(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.height / UNITS
        val step = GRID_STEP * u
        var index = 0
        var x = 0f
        while (x < size.width) {
            drawRect(
                color = Color(if (index % 5 == 0) BrandPalette.BattleGridLineStrong else BrandPalette.BattleGridLine),
                topLeft = Offset(x, 0f),
                size = Size(maxOf(1f, u), size.height),
            )
            x += step
            index++
        }
        index = 0
        var y = 0f
        while (y < size.height) {
            drawRect(
                color = Color(if (index % 5 == 0) BrandPalette.BattleGridLineStrong else BrandPalette.BattleGridLine),
                topLeft = Offset(0f, y),
                size = Size(size.width, maxOf(1f, u)),
            )
            y += step
            index++
        }

        val inset = FRAME_INSET * u
        val line = maxOf(2f, u)
        drawRect(
            color = Color(BrandPalette.BattleFrame),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            style = Stroke(width = line),
        )
        drawRect(
            color = Color(BrandPalette.BattleFrame).copy(alpha = 0.5f),
            topLeft = Offset(inset + 4 * u, inset + 4 * u),
            size = Size(size.width - 2 * inset - 8 * u, size.height - 2 * inset - 8 * u),
            style = Stroke(width = line),
        )
        val lit = Color(BrandPalette.BattleEdgeLit)
        val bar = maxOf(2f, u)
        drawRect(
            color = lit,
            topLeft = Offset(inset + CORNER_OFFSET * u, inset - bar / 2),
            size = Size(CORNER_LENGTH * u, bar),
        )
        drawRect(
            color = lit,
            topLeft = Offset(
                size.width - inset - CORNER_OFFSET * u - CORNER_LENGTH * u,
                size.height - inset - bar / 2,
            ),
            size = Size(CORNER_LENGTH * u, bar),
        )
    }
}

/**
 * The footage itself: a [TextureView] fed by one muted, looping [MediaPlayer], cropped to fill.
 *
 * <p>The cut follows the window: `battle_portrait` while it stands upright and `battle_landscape`
 * when it is wider than tall, swapped with the view itself so turning the phone never leaves the
 * other shape's clip on screen. The two resources are the same loop at the two shapes the launcher
 * is shown in, so either one reaches `cover` already close to its window's aspect.
 *
 * <p>Every failure is silent by design - the footage is decoration, and a device without the codec
 * or a test host without a media stack still gets the ground, the grid and the frame. The player is
 * released with the surface and paused with the Activity, so it never decodes behind the game or
 * while the launcher is in the background.
 */
@Composable
private fun BattleFootage(modifier: Modifier = Modifier) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val clip = if (landscape) R.raw.battle_landscape else R.raw.battle_portrait
    // Keyed so a rotation tears this down and builds the other cut's player, rather than leaving a
    // prepared player pointed at the shape the window no longer has.
    key(clip) { BattleClip(clip = clip, modifier = modifier) }
}

/** One cut of the loop: its own view, its own decoder, released with the composition. */
@Composable
private fun BattleClip(@RawRes clip: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = remember(context) { BattleTextureView(context, clip) }

    DisposableEffect(lifecycleOwner, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.resume()
                Lifecycle.Event.ON_PAUSE -> view.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view.releasePlayer()
        }
    }

    AndroidView(factory = { view }, modifier = modifier)
}

/**
 * The [TextureView] half of [BattleFootage]: one decoder for [clip], created when the surface
 * arrives and released when it goes away, exactly as the reference's view does it.
 */
private class BattleTextureView(context: Context, @RawRes private val clip: Int) :
    TextureView(context),
    TextureView.SurfaceTextureListener {

    private var player: MediaPlayer? = null
    private var surface: Surface? = null

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture)
        val created = MediaPlayer()
        try {
            created.setDataSource(
                context,
                Uri.parse("android.resource://${context.packageName}/$clip"),
            )
            created.setSurface(surface)
            created.isLooping = true
            created.setVolume(0f, 0f)
            created.setOnPreparedListener { started -> if (started === player) started.start() }
            created.setOnVideoSizeChangedListener { _, videoWidth, videoHeight ->
                cover(videoWidth, videoHeight)
            }
            created.setOnErrorListener { _, _, _ ->
                releasePlayer()
                true
            }
            player = created
            created.prepareAsync()
        } catch (failure: Exception) {
            created.release()
            surface?.release()
            surface = null
            player = null
        }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        player?.let { cover(it.videoWidth, it.videoHeight) }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        releasePlayer()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    fun pause() {
        val playing = player ?: return
        try {
            if (playing.isPlaying) playing.pause()
        } catch (failure: IllegalStateException) {
            // A player released under us: the surface is going away and nothing needs pausing.
        }
    }

    fun resume() {
        val playing = player ?: return
        try {
            if (!playing.isPlaying) playing.start()
        } catch (failure: IllegalStateException) {
            // Not prepared yet, or already released: the prepared listener starts it when it can.
        }
    }

    fun releasePlayer() {
        player?.let { playing ->
            try {
                playing.release()
            } catch (failure: IllegalStateException) {
                // Already released.
            }
        }
        player = null
        surface?.release()
        surface = null
    }

    /** object-fit: cover - the frame scaled to fill the view, the overflow cut evenly. */
    private fun cover(videoWidth: Int, videoHeight: Int) {
        if (videoWidth <= 0 || videoHeight <= 0 || width <= 0 || height <= 0) return
        val scale = maxOf(width.toFloat() / videoWidth, height.toFloat() / videoHeight)
        val matrix = Matrix()
        matrix.setScale(
            videoWidth * scale / width,
            videoHeight * scale / height,
            width / 2f,
            height / 2f,
        )
        setTransform(matrix)
    }
}
