package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.ocmobile.Graph

/**
 * A press like in Claude: no ripple, a slight "sink" and dimming; a long press vibrates.
 * [scale] = 1f turns off shrinking (for wide rows only the dimming stays).
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tap(
    enabled: Boolean = true,
    scale: Float = 0.96f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // it sinks fast and comes back with a little spring, like it's held by a magnet
    val s by animateFloatAsState(
        if (pressed && enabled) scale else 1f,
        if (pressed) spring(Spring.DampingRatioNoBouncy, Spring.StiffnessHigh) else androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.TAP, easing = app.ocmobile.ui.theme.Mo.Out),
        label = "press",
    )
    val a by animateFloatAsState(if (pressed && enabled) 0.72f else 1f, androidx.compose.animation.core.tween(Mo.TAP, easing = Mo.Out), label = "pressAlpha")
    val haptic = LocalHapticFeedback.current
    this
        .graphicsLayer { scaleX = s; scaleY = s; alpha = a }
        .combinedClickable(
            interactionSource = source, indication = null, enabled = enabled,
            onLongClick = onLongClick?.let { l -> { if (Graph.prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress); l() } },
            onClick = onClick,
        )
}

/** A long press with no visual feedback (for messages in a list: otherwise the dimming flickers while scrolling). */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.longPress(onLong: () -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    combinedClickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onLongClick = { if (Graph.prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLong() },
        onClick = {},
    )
}

/**
 * A long press over a row that already has its own click (a picker row, a settings row): it watches before the
 * row does, and once the press is long it takes the rest of the gesture so the row's click doesn't fire too.
 */
fun Modifier.longPressOver(onLong: (() -> Unit)?): Modifier = if (onLong == null) this else composed {
    val haptic = LocalHapticFeedback.current
    pointerInput(onLong) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            }
            if (up == null) {
                if (Graph.prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLong()
                do {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
            }
        }
    }
}
