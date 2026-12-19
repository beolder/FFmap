package com.ffmap.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Keeps touches on a Compose overlay from falling through to the WebView map
 * underneath. The modifier must be present on the overlay, but must NOT
 * consume the events: scrollable children need the un-consumed down event to
 * pass touch slop and start a drag. Consuming here (as an earlier version did)
 * made the route list, search results and settings impossible to scroll while
 * buttons still worked.
 */
internal fun Modifier.blockMapTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent()
        }
    }
}
