package app.sakin.launcher.ambient

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val TileShape = RoundedCornerShape(16.dp)

/**
 * A live miniature of [style] (a 9:16 rounded tile, 120 dp wide unless the caller sizes it): the
 * same drawing code as the home background at a small size, over a clear sky at the current time.
 * It animates only while it is on screen (and the app is resumed), so a scrolling row of them
 * costs nothing for the tiles that are scrolled away. [words] only matter for
 * [SkyStyle.STARS_WORDS].
 */
@Composable
fun SkyPreview(style: SkyStyle, words: List<String>, modifier: Modifier = Modifier) {
    var onScreen by remember { mutableStateOf(true) }
    val window = rememberUpdatedState(LocalWindowInfo.current.containerSize)
    val ambient = remember { Ambient() }
    SkyScene(
        style = style,
        words = words,
        ambientIn = ambient,
        animate = onScreen,
        preview = true,
        modifier = Modifier.then(modifier)
            .width(120.dp)
            .aspectRatio(9f / 16f)
            .clip(TileShape)
            .onGloballyPositioned { c ->
                val b = c.boundsInWindow(); val win = window.value
                onScreen = c.isAttached && b.right > 0f && b.left < win.width && b.bottom > 0f && b.top < win.height
            },
    )
}

/**
 * The six styles as a horizontally scrolling row of live tiles with names. The selected tile has
 * a ring; each is one 120 dp-wide target (far over 48 dp) described as "Aurora" or "Aurora, selected".
 */
@Composable
fun SkyStylePicker(selected: SkyStyle, onSelect: (SkyStyle) -> Unit, words: List<String>, modifier: Modifier = Modifier) {
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (style in SkyStyle.entries) {
            val isSelected = style == selected
            Column(
                Modifier.width(126.dp)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(style) })
                    .clearAndSetSemantics { contentDescription = if (isSelected) "${style.label}, selected" else style.label },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(19.dp),
                    ).padding(3.dp),
                ) { SkyPreview(style, words) }
                Text(
                    style.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
            }
        }
    }
}
