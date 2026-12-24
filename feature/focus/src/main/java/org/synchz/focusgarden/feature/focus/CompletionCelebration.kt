package org.synchz.focusgarden.feature.focus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

private const val CELEBRATION_MILLIS = 900

/** When the completion celebration plays. Pure, so it can be tested without a screen. */
internal object CelebrationRules {
    /**
     * Plays only for a completion that has not been celebrated yet, that this screen watched
     * happen (a session was active in this composition), and when motion is allowed. A completion
     * that is already on screen after a restart or recreation is shown finished instead.
     */
    fun shouldPlay(
        completionId: Long?,
        celebratedId: Long?,
        watchedSessionRun: Boolean,
        reduceMotion: Boolean,
    ): Boolean =
        completionId != null && completionId != celebratedId && watchedSessionRun && !reduceMotion
}

/**
 * Growth of the celebration, from 0 to 1, as a lambda read during draw. The last celebrated
 * completion id is saved with the instance state, so rotation and recreation never replay it, and
 * it is marked as celebrated the moment it is first seen, whether it plays or not.
 *
 * This is state of the animation, not of the session: it does not read a clock and changes
 * nothing in the domain.
 *
 * @param onStarted Called once when the animation starts. Used by tests to count starts.
 */
@Composable
internal fun rememberCelebrationGrowth(
    completionId: Long?,
    watchedSessionRun: Boolean,
    reduceMotion: Boolean,
    onStarted: () -> Unit,
): () -> Float {
    var celebratedId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Reduced motion is read when the animation starts (when this composition first sees the
    // completion id). Changing the setting while the animation runs does not affect it.
    val play = CelebrationRules.shouldPlay(completionId, celebratedId, watchedSessionRun, reduceMotion)
    // Starts at 0 only when it will play. Otherwise the finished state shows from the first frame.
    val growth = remember(completionId) {
        Animatable(if (completionId == null || play) 0f else 1f)
    }
    val currentOnStarted by rememberUpdatedState(onStarted)
    LaunchedEffect(completionId) {
        if (completionId == null) return@LaunchedEffect
        celebratedId = completionId
        if (play) {
            currentOnStarted()
            growth.animateTo(1f, tween(CELEBRATION_MILLIS, easing = FastOutSlowInEasing))
        }
    }
    return { growth.value }
}

/** A sprout that grows with [growth]. Decorative: it has no text and is not announced. */
@Composable
internal fun Sprout(
    growth: () -> Float,
    stemColor: Color,
    leafColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = FocusSpacing.sproutSize,
) {
    Box(
        modifier = modifier
            .size(size)
            .semantics { this[FocusSemanticsKeys.CelebrationGrowth] = growth() },
    ) {
        // Two leaf paths cached per size and rewound each frame, so the growth animation
        // allocates no path while it plays.
        Spacer(
            modifier = Modifier.size(size).drawWithCache {
                val left = Path()
                val right = Path()
                onDrawBehind { drawSprout(growth().coerceIn(0f, 1f), stemColor, leafColor, left, right) }
            },
        )
    }
}

private fun DrawScope.drawSprout(growth: Float, stemColor: Color, leafColor: Color, left: Path, right: Path) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val groundY = h * 0.9f
    drawLine(
        color = stemColor,
        start = Offset(cx - w * 0.3f, groundY),
        end = Offset(cx + w * 0.3f, groundY),
        strokeWidth = w * 0.05f,
        cap = StrokeCap.Round,
    )
    if (growth <= 0f) return
    val topY = groundY - h * 0.5f * growth
    drawLine(
        color = stemColor,
        start = Offset(cx, groundY),
        end = Offset(cx, topY),
        strokeWidth = w * 0.06f,
        cap = StrokeCap.Round,
    )
    val baseY = topY + h * 0.12f * growth
    val reach = w * 0.38f * growth
    val rise = h * 0.3f * growth
    left.rewind()
    left.apply {
        moveTo(cx, baseY)
        cubicTo(cx - reach * 0.9f, baseY, cx - reach, baseY - rise * 0.8f, cx - reach, baseY - rise)
        cubicTo(cx - reach * 0.35f, baseY - rise, cx, baseY - rise * 0.6f, cx, baseY)
        close()
    }
    right.rewind()
    right.apply {
        moveTo(cx, baseY)
        cubicTo(cx + reach * 0.9f, baseY, cx + reach, baseY - rise * 0.8f, cx + reach, baseY - rise)
        cubicTo(cx + reach * 0.35f, baseY - rise, cx, baseY - rise * 0.6f, cx, baseY)
        close()
    }
    drawPath(left, leafColor)
    drawPath(right, leafColor)
}
