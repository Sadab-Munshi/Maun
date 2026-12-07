package org.maun.messenger.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun shouldSwitchHomeTab(distance: Float, threshold: Float, toCalls: Boolean): Boolean =
    abs(distance) >= threshold && if (toCalls) distance < 0 else distance > 0

/** Vertical scrolling and horizontal child controls take precedence over tab swipes. */
internal fun Modifier.homeTabSwipe(toCalls: Boolean, onSwitch: () -> Unit): Modifier = composed {
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    pointerInput(toCalls, onSwitch, threshold) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onHorizontalDrag = { _, amount -> distance += amount },
            onDragEnd = { if (shouldSwitchHomeTab(distance, threshold, toCalls)) onSwitch() },
        )
    }
}
