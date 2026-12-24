package org.synchz.focusgarden.feature.focus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

private const val FULL_CIRCLE_DEGREES = 360f
private const val TOP_START_ANGLE = -90f

/**
 * A circular countdown. The arc shows the part of the session that is still left, shrinking
 * clockwise from the top. Stateless: it only draws what it is given.
 *
 * Between two ticks the arc moves smoothly and linearly toward [nextProgress], the value expected
 * at the next tick, so it keeps moving without a jump. While counting down it never moves backwards. It snaps without
 * animation when [resetKey] changes (a session starts, ends or is restored). With [reduceMotion]
 * it never animates: it shows [progress] as it is, in steps.
 *
 * @param progress Share of the session that is done now, from 0 to 1.
 * @param nextProgress Share expected after [stepMillis], from [progress] to 1.
 * @param stepMillis Time between two updates of [progress]. Zero when it is not counting down.
 * @param resetKey Identity of what the ring shows. A new key snaps the ring to [progress].
 * @param description Spoken description for accessibility services.
 * @param reduceMotion True when the user switched animations off.
 * @param completionFill Share of the full ring painted in the completion color, from 0 to 1.
 * @param content Optional content centred inside the ring.
 */
@Composable
fun TimerRing(
    progress: Float,
    nextProgress: Float,
    stepMillis: Long,
    resetKey: Any?,
    description: String,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = FocusSpacing.ringMaxSize,
    strokeWidth: Dp = FocusSpacing.ringStroke,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    progressColor: Color = MaterialTheme.colorScheme.primary,
    completionColor: Color = MaterialTheme.colorScheme.tertiary,
    completionFill: () -> Float = { 0f },
    content: @Composable BoxScope.() -> Unit = {},
) {
    val target = progress.coerceIn(0f, 1f)
    val displayed = remember(resetKey) { Animatable(target) }
    LaunchedEffect(resetKey, target, nextProgress, stepMillis, reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        // While counting down the ring never moves backwards. When it stops (pause) it settles on
        // the exact value, a step back of less than one tick at most.
        val start = if (stepMillis > 0L) RingMotion.settle(displayed.value, target) else target
        displayed.snapTo(start)
        val end = nextProgress.coerceIn(start, 1f)
        if (stepMillis > 0L && end > start) {
            displayed.animateTo(end, tween(durationMillis = stepMillis.toInt(), easing = LinearEasing))
        }
    }
    // Reduced motion reads the given value directly, so it is final in the same frame.
    val shown: () -> Float = { if (reduceMotion) target else displayed.value }

    Box(
        modifier = modifier
            .size(size)
            .semantics {
                contentDescription = description
                this[FocusSemanticsKeys.RingProgress] = shown()
            },
        contentAlignment = Alignment.Center,
    ) {
        // The stroke and the arc geometry are built in the cache block: again when the size or a
        // captured value changes (about once per tick), not on every frame of the animation, which
        // only reruns onDrawBehind.
        Spacer(
            modifier = Modifier.size(size).drawWithCache {
                val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
                val inset = stroke.width / 2f
                val arcSize = Size(this.size.width - stroke.width, this.size.height - stroke.width)
                val topLeft = Offset(inset, inset)
                onDrawBehind {
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = FULL_CIRCLE_DEGREES,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                    )
                    drawArc(
                        color = progressColor,
                        startAngle = TOP_START_ANGLE,
                        sweepAngle = FULL_CIRCLE_DEGREES * (1f - shown()),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                    )
                    val fill = completionFill().coerceIn(0f, 1f)
                    if (fill > 0f) {
                        drawArc(
                            color = completionColor,
                            startAngle = TOP_START_ANGLE,
                            sweepAngle = FULL_CIRCLE_DEGREES * fill,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke,
                        )
                    }
                }
            },
        )
        content()
    }
}
