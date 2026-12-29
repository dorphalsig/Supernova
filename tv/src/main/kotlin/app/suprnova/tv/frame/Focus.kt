package app.suprnova.tv.frame

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

private val ARROWS = setOf(FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right)

/** The direction keys do not take the focus out of this group, such as an open menu or panel. The app can still move it. */
fun Modifier.keepsFocus(): Modifier = focusProperties { onExit = { if (requestedFocusDirection in ARROWS) cancelFocusChange() } }

/** Calls [action] when [key] goes down. A held key counts once, so that it does not run through several areas. */
internal fun Modifier.onKey(key: Key, action: () -> Unit) = onPreviewKeyEvent { event ->
    if (event.key != key) return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) action()
    true
}
