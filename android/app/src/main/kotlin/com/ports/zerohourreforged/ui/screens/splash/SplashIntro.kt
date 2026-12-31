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

package com.ports.zerohourreforged.ui.screens.splash

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.em
import com.ports.zerohourreforged.BuildConfig
import com.ports.zerohourreforged.R
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// The launcher's opening, ported from the original project's own splash
// (olcayseygan/CnCGeneralsZH-Reforged, v5.1.0, GeneralsMD/Android/.../Look.java, `class Splash`), so the
// two builds open the same way. Its numbers are kept as they are: the palette, the unit that makes the
// screen 460.8 of them tall, and every offset below, which is why they read as the original's rather
// than as this file's.

private val Ground = Color(0xFF06080E)
private val Frame = Color(0xFF2F37A8)
private val EdgeLit = Color(0xFF00E3FF)
private val Active = Color(0xFFBAFF0C)
private val Muted = Color(0xFFA4AABE)
private val Soft = Color(0xFFD6DAE4)

/** The original scales everything from the screen's height: 460.8 of its units fill it. */
private const val UNITS_PER_SCREEN = 460.8f

private const val LOGO_HEIGHT = 150f
private const val RADAR_RADIUS = 115f
private const val NAME_SIZE = 34f
private const val TAG_SIZE = 15f
private const val SWEEP_WIDTH = 220f
private const val FRAME_INSET = 10f
private const val BODY_SIZE = 16f
private const val SMALL_SIZE = 13f
private const val INSET = 36f

/** What the picture keeps clear of frame A, in the same units. */
private const val SIDE_MARGIN = FRAME_INSET + 8f

private const val SWEEP_PERIOD_MILLIS = 1_600L
private const val RADAR_PERIOD_MILLIS = 4_000L

/** The emblem inside the icon: the original's crop of a 432px master, and the master's size. */
private const val LOGO_SOURCE = 432f
private val LOGO_CROP = IntRect(95, 100, 337, 332)

/** One of the two slow blue lights. */
private class Light(
    val radius: Float,
    val centreX: Float,
    val centreY: Float,
    val driftX: Float,
    val driftY: Float,
    val speedX: Float,
    val speedY: Float,
    val phase: Float,
    val colour: Color,
    val alpha: Float,
)

private val Lights = listOf(
    Light(0.50f, 0.25f, 0.35f, 0.10f, 0.10f, 0.08f, 0.11f, 0.0f, Color(0xFF2534FF), 0x30 / 255f),
    Light(0.45f, 0.78f, 0.65f, 0.10f, 0.12f, 0.09f, 0.07f, 2.1f, Color(0xFF2F37A8), 0x40 / 255f),
)

/** The radar's blips: angle in degrees, distance as a share of the radar's radius. */
private val Blips = listOf(35f to 0.72f, 118f to 0.48f, 200f to 0.86f, 255f to 0.35f, 320f to 0.62f)

/** How long the opening is held, and how long it takes to get out of the way. */
private const val HOLD_MILLIS = 1_500L
private const val FADE_OUT_MILLIS = 320

/**
 * Whether this launch plays the opening.
 *
 * <p>Once per process: the launcher is created again every time the game hands the screen back, and
 * an opening on every return would be a wait, not a greeting. Off when the device has animations
 * turned off (the accessibility setting, and the state a battery saver puts the phone in), because
 * the opening is nothing but movement. Off under Robolectric, where the tests drive the launcher's
 * own controls and an overlay over them would take the taps the tests send.
 */
internal fun consumeBootIntro(): Boolean {
    if (played) return false
    played = true
    if (Build.FINGERPRINT?.startsWith("robolectric") == true) return false
    if (!ValueAnimator.areAnimatorsEnabled()) return false
    return true
}

/** Process-wide, so a second launcher does not replay the opening. */
private var played = false

/**
 * The launcher's opening: the original project's splash, drawn over a launcher that has already
 * composed underneath, so it costs no startup time.
 *
 * <p>The picture is the original's: the ruler grid over two slow, dim blue lights, frame A round the
 * screen, a radar turning behind the winged shield with blips lighting as the beam passes, ZERO HOUR
 * under it with REFORGED beneath, a sweep for "working", the credit line, and the version in the
 * corner. Everything moves on the clock and nothing on progress, exactly as the original does.
 *
 * <p>A tap anywhere leaves early, and it is gone after about 1.8 seconds either way.
 *
 * @param onFinished called once, when the opening has faded out or the player tapped it away.
 */
@Composable
internal fun SplashIntro(modifier: Modifier = Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    val measurer = rememberTextMeasurer()
    val logo = rememberSplashLogo(context)
    val finished = rememberUpdatedState(onFinished)
    var done by remember { mutableStateOf(false) }

    fun finish() {
        if (done) return
        done = true
        finished.value()
    }

    val clock = remember { mutableLongStateOf(0L) }
    val veil = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        while (true) {
            withInfiniteAnimationFrameMillis { frame -> clock.longValue = frame }
        }
    }

    LaunchedEffect(Unit) {
        delay(HOLD_MILLIS)
        veil.animateTo(0f, tween(FADE_OUT_MILLIS, easing = LinearEasing))
        finish()
    }

    val name = stringResource(R.string.splash_name)
    val tag = stringResource(R.string.splash_tag)
    val line = stringResource(R.string.splash_powered_by)
    val version = "v" + BuildConfig.VERSION_NAME

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = veil.value }
            .pointerInput(Unit) { detectTapGestures { finish() } },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawSplash(clock.longValue, logo, measurer, name, tag, line, version)
        }
    }
}

/**
 * The unit the picture is drawn in, fitted to this window.
 *
 * <p>The original takes it from the height alone (`height / 460.8`), which is right for the landscape
 * phone it was written for and cuts the picture in half on a portrait one: the radar is 230 units
 * across and the sweep 220, so a phone that is taller than it is wide loses their ends, and a phone
 * in Arabic loses the end of the credit line. The height rule stands wherever the picture fits, and
 * the unit is narrowed only by as much as the widest thing in it needs - the radar, the sweep, or a
 * line of the wordmark measured in the launcher's own language, since "Powered by Reda Fayez" and its
 * Arabic are not the same length.
 *
 * <p>Nothing here iterates: every width in the picture is the font size times a constant, so a width
 * measured at one unit is the same number of units at any other.
 */
private fun DrawScope.fitUnit(
    w: Float,
    h: Float,
    measurer: TextMeasurer,
    name: String,
    tag: String,
    line: String,
): Float {
    val u = h / UNITS_PER_SCREEN
    var widest = max(2 * RADAR_RADIUS, SWEEP_WIDTH)
    widest = max(widest, lineWidth(name, NAME_SIZE, 0.14f, FontWeight.Bold, u, measurer))
    widest = max(widest, lineWidth(tag, TAG_SIZE, 0.6f, FontWeight.Bold, u, measurer))
    widest = max(widest, lineWidth(line, BODY_SIZE, 0.04f, FontWeight.Normal, u, measurer))
    val usable = w / u - 2 * SIDE_MARGIN
    return if (widest <= usable || usable <= 0f) u else u * (usable / widest)
}

/** How wide [text] is in units of the picture when it is drawn at [sizeUnits]. */
private fun DrawScope.lineWidth(
    text: String,
    sizeUnits: Float,
    spacing: Float,
    weight: FontWeight,
    u: Float,
    measurer: TextMeasurer,
): Float = measurer
    .measure(AnnotatedString(text), style(sizeUnits * u, Color.White, spacing, weight), maxLines = 1)
    .size.width / u

/**
 * One frame of the opening, in the original's order and with the original's numbers.
 *
 * <p>Drawn in a canvas rather than composed out of `Text`s and `Box`es because that is what the
 * original does: the layout is the offsets of one picture, and the radar, the grid and the sweep are
 * drawing, not views.
 */
private fun DrawScope.drawSplash(
    timeMillis: Long,
    logo: ImageBitmap?,
    measurer: TextMeasurer,
    name: String,
    tag: String,
    line: String,
    version: String,
) {
    val w = size.width
    val h = size.height
    val u = fitUnit(w, h, measurer, name, tag, line)
    val seconds = timeMillis / 1000f
    val cx = w / 2f

    drawRect(Ground)

    // Two lights, each drifting on its own slow circle.
    for (light in Lights) {
        val x = w * (light.centreX + light.driftX * sin(seconds * light.speedX * 2 * PI.toFloat() / 4 + light.phase))
        val y = h * (light.centreY + light.driftY * cos(seconds * light.speedY * 2 * PI.toFloat() / 4 + light.phase))
        val radius = light.radius * max(w, h)
        drawCircle(
            brush = Brush.radialGradient(
                0f to light.colour.copy(alpha = light.alpha),
                0.45f to light.colour.copy(alpha = 0x40 / 255f),
                1f to Color.Transparent,
                center = Offset(x, y),
                radius = radius,
            ),
            radius = radius,
            center = Offset(x, y),
        )
    }

    // The backdrop's ruler grid, every fifth line stronger.
    val step = 10f * u
    var index = 0
    var x = 0f
    while (x < w) {
        drawRect(
            color = Frame.copy(alpha = if (index % 5 == 0) 0x22 / 255f else 0x10 / 255f),
            topLeft = Offset(x, 0f),
            size = Size(1f, h),
        )
        x += step
        index++
    }
    index = 0
    var y = 0f
    while (y < h) {
        drawRect(
            color = Frame.copy(alpha = if (index % 5 == 0) 0x22 / 255f else 0x10 / 255f),
            topLeft = Offset(0f, y),
            size = Size(w, 1f),
        )
        y += step
        index++
    }

    drawRect(
        brush = Brush.radialGradient(
            0f to Color.Transparent,
            0.55f to Color.Transparent,
            1f to Color(0xD0000000),
            center = Offset(cx, h / 2f),
            radius = max(w, h) * 0.62f,
        ),
        size = size,
    )

    drawFrame(w, h, u)

    val logoHeight = LOGO_HEIGHT * u
    val logoTop = h * 0.40f - logoHeight * 0.72f
    drawRadar(Offset(cx, logoTop + logoHeight / 2f), u, timeMillis)

    if (logo != null) {
        val scale = logo.width / LOGO_SOURCE
        val cropLeft = (LOGO_CROP.left * scale).roundToInt()
        val cropTop = (LOGO_CROP.top * scale).roundToInt()
        val cropWidth = (LOGO_CROP.width * scale).roundToInt()
        val cropHeight = (LOGO_CROP.height * scale).roundToInt()
        val logoWidth = logoHeight * cropWidth / cropHeight
        drawImage(
            image = logo,
            srcOffset = IntOffset(cropLeft, cropTop),
            srcSize = IntSize(cropWidth, cropHeight),
            dstOffset = IntOffset((cx - logoWidth / 2f).roundToInt(), logoTop.roundToInt()),
            dstSize = IntSize(logoWidth.roundToInt(), logoHeight.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }

    val nameBase = logoTop + logoHeight + 70 * u
    drawCentred(name, NAME_SIZE * u, Color.White, 0.14f, FontWeight.Bold, cx, nameBase, measurer)
    drawCentred(tag, TAG_SIZE * u, Active, 0.6f, FontWeight.Bold, cx, nameBase + 26 * u, measurer)

    val sweepTop = nameBase + 52 * u
    val half = SWEEP_WIDTH * u / 2f
    val bar = max(2f, 2 * u)
    drawRect(Frame.copy(alpha = 0x80 / 255f), Offset(cx - half, sweepTop), Size(half * 2f, bar))
    val phase = (timeMillis % SWEEP_PERIOD_MILLIS) / SWEEP_PERIOD_MILLIS.toFloat()
    val eased = (1 - cos(phase * PI.toFloat())) / 2f
    val segment = half * 0.6f
    val from = max(cx - half, cx - half - segment + eased * (2 * half + segment))
    val to = min(cx + half, from + segment)
    drawRect(EdgeLit, Offset(from, sweepTop), Size(max(0f, to - from), bar))

    drawCentred(line, BODY_SIZE * u, Soft, 0.04f, FontWeight.Normal, cx, sweepTop + 32 * u, measurer)
    drawLeft(version, SMALL_SIZE * u, Muted, INSET * u, h - 24 * u, measurer)
}

/** Frame A round the whole screen, with the two lit edges the original lights. */
private fun DrawScope.drawFrame(w: Float, h: Float, u: Float) {
    val m = FRAME_INSET * u
    val line = max(2f, u)
    drawRect(Frame, Offset(m, m), Size(w - 2 * m, h - 2 * m), style = Stroke(line))
    drawRect(
        color = Color(0x802534FF),
        topLeft = Offset(m + 4 * u, m + 4 * u),
        size = Size(w - 2 * m - 8 * u, h - 2 * m - 8 * u),
        style = Stroke(line),
    )
    drawRect(EdgeLit, Offset(m + 20 * u, m - u), Size(85 * u, 2 * u))
    drawRect(EdgeLit, Offset(w - m - 105 * u, h - m - u), Size(85 * u, 2 * u))
}

/** Rings and a cross on a faint cyan glow, the beam turning clockwise, each blip lit as it passes. */
private fun DrawScope.drawRadar(centre: Offset, u: Float, timeMillis: Long) {
    val radius = RADAR_RADIUS * u
    val line = max(2f, u)
    val turn = (timeMillis % RADAR_PERIOD_MILLIS) * 360f / RADAR_PERIOD_MILLIS

    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0x3000E3FF),
            0.6f to Color(0x0C00E3FF),
            1f to Color.Transparent,
            center = centre,
            radius = radius,
        ),
        radius = radius,
        center = centre,
    )

    for (ring in 1..3) {
        drawCircle(
            color = Frame.copy(alpha = if (ring == 3) 0xA0 / 255f else 0x60 / 255f),
            radius = radius * ring / 3f,
            center = centre,
            style = Stroke(line),
        )
    }
    val faint = Frame.copy(alpha = 0x40 / 255f)
    drawLine(faint, Offset(centre.x - radius, centre.y), Offset(centre.x + radius, centre.y), line)
    drawLine(faint, Offset(centre.x, centre.y - radius), Offset(centre.x, centre.y + radius), line)

    rotate(turn, pivot = centre) {
        drawCircle(
            brush = Brush.sweepGradient(
                0f to Color(0x0000E3FF),
                0.7f to Color(0x0000E3FF),
                1f to Color(0x7800E3FF),
                center = centre,
            ),
            radius = radius,
            center = centre,
        )
        drawLine(Color(0xC000E3FF), centre, Offset(centre.x + radius, centre.y), line)
    }

    for ((angleDegrees, distance) in Blips) {
        val since = (turn - angleDegrees + 360f) % 360f
        if (since >= 240f) continue
        val angle = angleDegrees / 180f * PI.toFloat()
        drawCircle(
            color = EdgeLit.copy(alpha = 1f - since / 240f),
            radius = 3 * u,
            center = Offset(
                centre.x + cos(angle) * distance * radius,
                centre.y + sin(angle) * distance * radius,
            ),
        )
    }
}

/** A line of the wordmark, centred on [x] and sitting on [baseline]. */
private fun DrawScope.drawCentred(
    text: String,
    sizePx: Float,
    colour: Color,
    spacing: Float,
    weight: FontWeight,
    x: Float,
    baseline: Float,
    measurer: TextMeasurer,
) {
    val layout = measurer.measure(AnnotatedString(text), style(sizePx, colour, spacing, weight), maxLines = 1)
    drawText(layout, topLeft = Offset(x - layout.size.width / 2f, baseline - layout.firstBaseline))
}

/** A line that starts at [x], such as the version in the corner. */
private fun DrawScope.drawLeft(
    text: String,
    sizePx: Float,
    colour: Color,
    x: Float,
    baseline: Float,
    measurer: TextMeasurer,
) {
    val layout = measurer.measure(
        AnnotatedString(text),
        style(sizePx, colour, 0f, FontWeight.Normal),
        maxLines = 1,
    )
    drawText(layout, topLeft = Offset(x, baseline - layout.firstBaseline))
}

/**
 * The original's type: the platform's own sans, sized in pixels rather than in `sp`, because its
 * layout is a picture whose text has to land where the picture puts it whatever the font scale is.
 */
private fun DrawScope.style(sizePx: Float, colour: Color, spacing: Float, weight: FontWeight): TextStyle =
    TextStyle(
        color = colour,
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        fontSize = sizePx.toDp().toSp(),
        letterSpacing = spacing.em,
    )

/**
 * The emblem the radar turns behind, cropped to the mark itself as the original crops it.
 *
 * <p>Null is a real case, not a defensive flourish: a build whose decoder refuses the icon gets the
 * radar and the wordmark rather than a crash on the first frame of the launcher.
 */
@Composable
private fun rememberSplashLogo(context: Context): ImageBitmap? {
    if (LocalInspectionMode.current) return null
    return remember(context) {
        runCatching {
            val source = ImageDecoder.createSource(context.resources, R.drawable.ic_launcher_foreground)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.asImageBitmap()
        }.getOrNull()
    }
}
