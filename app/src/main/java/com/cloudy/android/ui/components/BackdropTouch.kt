package com.cloudy.android.ui.components

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Observes stage touches without consuming pager, slider, or button gestures. */
@Stable
internal class BackdropTouch {
    var position by mutableStateOf(Offset(0.5f, 0.5f))
    var pull by mutableStateOf(Offset.Zero)
    var taps by mutableIntStateOf(0)
}

internal val LocalBackdropTouch = staticCompositionLocalOf<BackdropTouch?> { null }

internal fun Modifier.backdropTouchInput(touch: BackdropTouch): Modifier = pointerInput(touch) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.pressed || it.previousPressed } ?: continue
            if (change.pressed) {
                touch.position = Offset(change.position.x / size.width.coerceAtLeast(1),
                    change.position.y / size.height.coerceAtLeast(1))
                touch.pull = change.position - change.previousPosition
                if (!change.previousPressed) touch.taps++
            } else touch.pull = Offset.Zero
        }
    }
}
