package app.sakin.launcher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.sakin.launcher.ui.OnBase
import app.sakin.launcher.ui.Sakin

/** Puts the menu's top-left corner at [at] (window pixels), moved back inside the window if it would run off an edge. */
private class AtPoint(private val at: Offset, private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(
            at.x.toInt().coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)),
            at.y.toInt().coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)),
        )
}

/**
 * The small glass menu a long-press on empty Home space opens, at the touch point: Settings, Animation, Show/Hide apps.
 * Drawn in the Light/Dark palette (Home itself is always dark). Tapping outside or Back closes it.
 */
@Composable
fun HomeMenu(at: Offset, appsVisible: Boolean, onSettings: () -> Unit, onAnimation: () -> Unit, onToggleApps: () -> Unit, onDismiss: () -> Unit) {
    OnBase {
        val shape = RoundedCornerShape(20.dp)
        Popup(AtPoint(at, margin = 24), onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
            Column(
                Modifier.widthIn(min = 200.dp, max = 260.dp).clip(shape).background(Sakin.sheet).border(1.dp, Sakin.glassStroke, shape).padding(vertical = 6.dp)
            ) {
                MenuItem("Settings") { onDismiss(); onSettings() }
                MenuItem("Animation") { onDismiss(); onAnimation() }
                MenuItem(if (appsVisible) "Hide apps" else "Show apps") { onDismiss(); onToggleApps() }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(label, style = TextStyle(fontSize = 16.sp, color = Sakin.ink)) }
}
