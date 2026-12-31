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
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ports.zerohourreforged.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the medallion takes to arrive, and the title and the credit behind it. */
private const val MEDALLION_ENTER_MILLIS = 650
private const val TITLE_DELAY_MILLIS = 220L
private const val CREDIT_DELAY_MILLIS = 760L
private const val TEXT_FADE_MILLIS = 600

/** How long the whole thing is held, and how long it takes to get out of the way. */
private const val HOLD_MILLIS = 1_500L
private const val FADE_OUT_MILLIS = 320

/**
 * Whether this launch plays the boot intro.
 *
 * <p>Once per process: the launcher is created again every time the game hands the screen back, and
 * a boot animation on every return would be a wait, not a greeting. Off when the device has
 * animations turned off (the accessibility setting, and the state a battery saver puts the phone
 * in), because the intro *is* the animation and nothing is left of it without one. Off under
 * Robolectric, where the tests drive the launcher's own controls and an overlay over them would
 * take the taps the tests send.
 */
internal fun consumeBootIntro(): Boolean {
    if (played) return false
    played = true
    if (Build.FINGERPRINT?.startsWith("robolectric") == true) return false
    if (!ValueAnimator.areAnimatorsEnabled()) return false
    return true
}

/** Process-wide, so a second launcher does not replay the intro. */
private var played = false

/**
 * The boot intro: the launcher's own icon, set as a lit medallion, turning into the launcher.
 *
 * <p>The medallion is not drawn here. It is a render - `res/raw/splash_intro.webp`, 45 frames of a
 * path-traced scene in which the icon is cut out of a dark steel disc with a brass ring, the camera
 * dollies in, a key light sweeps a glint across the metal and a lit arc runs round the ring. The
 * scene that produced it is `android/branding/splash/intro.pipe`, so the asset is regenerated from
 * the icon rather than redrawn by hand. Everything the animation cannot do - the ground, the title,
 * the credit - is Compose, which is what keeps it sharp at any density and correct in either
 * appearance.
 *
 * <p>Nothing here delays the launcher: this draws over a screen that is already composed underneath,
 * and it is gone after about 1.8 seconds. A tap anywhere leaves early, which is the answer for a
 * player who has seen it.
 *
 * @param onFinished called once, when the intro has faded out or the player tapped it away.
 */
@Composable
internal fun SplashIntro(modifier: Modifier = Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val finished = rememberUpdatedState(onFinished)
    var done by remember { mutableStateOf(false) }

    fun finish() {
        if (done) return
        done = true
        finished.value()
    }

    val enter = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    val credit = remember { Animatable(0f) }
    val veil = remember { Animatable(1f) }
    val medallion = rememberSplashAnimation(context)

    DisposableEffect(medallion) {
        onDispose { (medallion as? AnimatedImageDrawable)?.stop() }
    }

    LaunchedEffect(Unit) {
        launch { enter.animateTo(1f, tween(MEDALLION_ENTER_MILLIS, easing = FastOutSlowInEasing)) }
        launch {
            delay(TITLE_DELAY_MILLIS)
            title.animateTo(1f, tween(TEXT_FADE_MILLIS, easing = FastOutSlowInEasing))
        }
        launch {
            delay(CREDIT_DELAY_MILLIS)
            credit.animateTo(1f, tween(TEXT_FADE_MILLIS, easing = FastOutSlowInEasing))
        }
        delay(HOLD_MILLIS)
        veil.animateTo(0f, tween(FADE_OUT_MILLIS, easing = LinearEasing))
        finish()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = veil.value }
            .background(
                Brush.verticalGradient(listOf(colors.background, colors.surfaceContainerLowest)),
            )
            .pointerInput(Unit) { detectTapGestures { finish() } },
        contentAlignment = Alignment.Center,
    ) {
        val side = minOf(maxWidth, maxHeight) * 0.58f
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(side)
                    .graphicsLayer {
                        alpha = enter.value
                        val grow = 0.9f + 0.1f * enter.value
                        scaleX = grow
                        scaleY = grow
                        translationY = (1f - enter.value) * 24.dp.toPx()
                    }
                    .drawBehind {
                        // A soft pool of light under the medallion, so it sits in the ground rather
                        // than on top of it.
                        val radius = size.minDimension * 0.62f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    colors.primary.copy(alpha = 0.20f * enter.value),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = radius,
                            ),
                            radius = radius,
                            center = Offset(size.width / 2f, size.height / 2f),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (medallion != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            ImageView(viewContext).apply {
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                setImageDrawable(medallion)
                                (medallion as? AnimatedImageDrawable)?.start()
                            }
                        },
                    )
                } else {
                    // A decoder that refused the animation still gets the icon on screen; the
                    // Compose entrance above is what carries the intro in that case.
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(Modifier.height(28.dp))

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                textAlign = TextAlign.Center,
                color = colors.onBackground,
                modifier = Modifier.graphicsLayer {
                    alpha = title.value
                    translationY = (1f - title.value) * 12.dp.toPx()
                },
            )

            Spacer(Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.splash_powered_by),
                style = MaterialTheme.typography.labelLarge,
                letterSpacing = 2.sp,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    alpha = credit.value
                    translationY = (1f - credit.value) * 10.dp.toPx()
                },
            )
        }
    }
}

/**
 * The medallion, decoded once, or null when the platform's decoder will not take it.
 *
 * <p>Null is a real case, not a defensive flourish: an animated WebP needs `AnimatedImageDrawable`
 * (API 28 and later, which this app's floor is above) and a decoder that reports the animation, and
 * a build with a stripped decoder, or a preview, gets the still icon instead of a crash on the first
 * frame of the launcher.
 */
@Composable
private fun rememberSplashAnimation(context: Context): Drawable? {
    if (LocalInspectionMode.current) return null
    return remember(context) {
        runCatching {
            ImageDecoder.decodeDrawable(
                ImageDecoder.createSource(context.resources, R.raw.splash_intro),
            )
        }.getOrNull()?.also { drawable ->
            // Play it once: the medallion is an arrival, not a loop.
            (drawable as? AnimatedImageDrawable)?.repeatCount = 0
        }
    }
}
