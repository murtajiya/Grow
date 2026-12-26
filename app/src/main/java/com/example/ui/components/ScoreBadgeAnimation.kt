package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Returns a subtle scale factor that pulses (`1f -> 1.12f -> 1f`) ONLY when [valueKey]
 * genuinely updates after initial composition (never on first mount/scroll into view).
 */
@Composable
fun rememberScoreUpdatePulseScale(valueKey: Any?): Float {
    val scale = remember { Animatable(1f) }
    var hasInitialized by remember { mutableStateOf(false) }
    var lastSeen by remember { mutableStateOf<Any?>(valueKey) }

    LaunchedEffect(valueKey) {
        if (!hasInitialized) {
            hasInitialized = true
            lastSeen = valueKey
            return@LaunchedEffect
        }
        if (lastSeen != valueKey) {
            lastSeen = valueKey
            scale.snapTo(1f)
            scale.animateTo(
                targetValue = 1.12f,
                animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing)
            )
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    return scale.value
}

/**
 * Smoothly animates badge background color and pulses scale subtly when [valueKey] updates.
 * Preserves existing layout bounds without shifting surrounding content.
 */
@Composable
fun AnimatedScoreBadgeSurface(
    valueKey: Any?,
    targetContainerColor: Color,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(5.dp),
    content: @Composable () -> Unit
) {
    val animatedBg by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "score_badge_bg"
    )
    val pulseScale = rememberScoreUpdatePulseScale(valueKey)

    Surface(
        shape = shape,
        color = animatedBg,
        modifier = modifier.graphicsLayer {
            scaleX = pulseScale
            scaleY = pulseScale
        },
        content = content
    )
}

/**
 * Compact Table View score cell that smoothly transitions color and pulses subtly when [valueKey] updates.
 */
@Composable
fun AnimatedCompactScoreText(
    valueKey: Any?,
    text: String,
    targetColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.End,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "score_cell_color"
    )
    val pulseScale = rememberScoreUpdatePulseScale(valueKey)

    Text(
        text = text,
        style = style,
        color = animatedColor,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = overflow,
        modifier = modifier.graphicsLayer {
            scaleX = pulseScale
            scaleY = pulseScale
        }
    )
}
