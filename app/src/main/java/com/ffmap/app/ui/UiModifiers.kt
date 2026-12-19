package com.ffmap.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Consumes pointer events that no child consumed. Compose overlays sit above
 * the WebView map; without this, empty panel areas can leak drags/taps to the
 * map underneath. Child clickables and scrollables see and consume events
 * before this parent pass.
 */
internal fun Modifier.blockMapTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            event.changes.forEach { change ->
                if (!change.isConsumed) change.consume()
            }
        }
    }
}
