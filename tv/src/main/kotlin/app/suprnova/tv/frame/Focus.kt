package app.suprnova.tv.frame

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties

private val ARROWS = setOf(FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right)

/** The direction keys do not take the focus out of this group, such as an open menu or panel. The app can still move it. */
fun Modifier.keepsFocus(): Modifier = focusProperties { onExit = { if (requestedFocusDirection in ARROWS) cancelFocusChange() } }
