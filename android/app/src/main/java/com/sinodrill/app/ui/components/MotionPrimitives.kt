package com.sinodrill.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.SinoDrillMotion
import kotlinx.coroutines.delay

/**
 * Remembers the system `ANIMATOR_DURATION_SCALE == 0` reduced-motion flag cleanly.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { SinoDrillMotion.isReducedMotion(context) }
}

/**
 * Subtle tactile scale-down feedback while pressed (ink-seal press physics).
 * Respects reduced motion and keeps zero layout impact via `graphicsLayer`.
 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val reducedMotion = rememberReducedMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) pressedScale else 1f,
        animationSpec = if (reducedMotion) {
            tween(0)
        } else {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        },
        label = "press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Crisp horizontal dampened shake when [trigger] flips true (e.g., wrong quiz submission).
 * Finite animation so Robolectric and battery life stay completely happy.
 */
fun Modifier.shakeOnError(
    trigger: Boolean,
    key: Any? = Unit,
    amplitudeDp: Float = 6f
): Modifier = composed {
    val reducedMotion = rememberReducedMotion()
    val offsetX = remember { Animatable(0f) }
    LaunchedEffect(trigger, key) {
        if (trigger && !reducedMotion) {
            offsetX.snapTo(0f)
            val pattern = listOf(amplitudeDp, -amplitudeDp * 0.78f, amplitudeDp * 0.52f, -amplitudeDp * 0.28f, 0f)
            for (target in pattern) {
                offsetX.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 48, easing = SinoDrillMotion.EasingStandard)
                )
            }
        } else {
            offsetX.snapTo(0f)
        }
    }
    this.graphicsLayer {
        translationX = offsetX.value * density
    }
}

/**
 * Subtle ink-on-paper entrance settle (fade + gentle upward float).
 * Fires once on composition; snaps immediately when reduced motion is enabled.
 */
@Composable
fun StaggeredReveal(
    delayMs: Int = 0,
    offsetYPx: Int = 18,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    var visible by remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            if (delayMs > 0) delay(delayMs.toLong())
            visible = true
        }
    }
    if (reducedMotion) {
        content()
    } else {
        AnimatedVisibility(
            visible = visible,
            modifier = modifier,
            enter = fadeIn(
                animationSpec = tween(SinoDrillMotion.EMPHASIS_MS, easing = SinoDrillMotion.EasingStandard)
            ) + slideInVertically(
                initialOffsetY = { offsetYPx },
                animationSpec = tween(SinoDrillMotion.EMPHASIS_MS, easing = SinoDrillMotion.EasingStandard)
            )
        ) {
            content()
        }
    }
}

/**
 * Tabular-numeral rolling integer counter for dashboard quotas, streaks, and statistics.
 */
@Composable
fun AnimatedIntText(
    value: Int,
    modifier: Modifier = Modifier,
    color: Color = LocalSinoDrillColors.current.textPrimary,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    prefix: String = "",
    suffix: String = "",
    maxLines: Int = 1,
    durationMs: Int = SinoDrillMotion.EMPHASIS_MS
) {
    val reducedMotion = rememberReducedMotion()
    val animated by animateIntAsState(
        targetValue = value,
        animationSpec = if (reducedMotion) tween(0) else tween(durationMs, easing = SinoDrillMotion.EasingStandard),
        label = "animated_int"
    )
    Text(
        text = "$prefix$animated$suffix",
        modifier = modifier,
        maxLines = maxLines,
        color = color,
        style = TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFeatureSettings = "tnum"
        )
    )
}

/**
 * Smoothly animated linear progress bar matching SinoDrill's rounded hairline aesthetic.
 */
@Composable
fun SmoothProgressBar(
    targetProgress: Float,
    modifier: Modifier = Modifier,
    color: Color = LocalSinoDrillColors.current.secondary,
    trackColor: Color = LocalSinoDrillColors.current.surfaceVariant,
    durationMs: Int = SinoDrillMotion.EMPHASIS_MS
) {
    val reducedMotion = rememberReducedMotion()
    val clamped = targetProgress.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (reducedMotion) tween(0) else tween(durationMs, easing = SinoDrillMotion.EasingStandard),
        label = "smooth_progress"
    )
    LinearProgressIndicator(
        progress = { animated },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {}
    )
}
