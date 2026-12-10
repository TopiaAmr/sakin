package app.sakin.launcher.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The sky styles the background can show. The names are the values of the `sky_style` preference. */
enum class SkyStyle(val label: String, val hint: String) {
    STARS_WORDS("Stars and words", "The star sky that writes your words"),
    SOLAR("Solar system", "Planets turning around a soft sun"),
    AURORA("Aurora", "Slow ribbons of light"),
    CONSTELLATIONS("Constellations", "Stars joined by thin lines"),
    GRADIENT("Gradient", "A calm colour that follows the time of day"),
    OFF("Off", "A still sky");

    companion object {
        fun parse(s: String?): SkyStyle = entries.firstOrNull { it.name == s } ?: STARS_WORDS
    }
}

/** The words the sky writes: 1 to 3 words of up to 10 characters, stored separated by `|`. */
object SkyWords {
    const val DEFAULT = "Topia|Asia"
    const val MAX_WORDS = 3
    const val MAX_LENGTH = 10

    /** Words from what was typed (spaces, commas or `|` between them); empty when nothing usable. */
    fun parse(text: String): List<String> =
        text.split(' ', ',', '|', '\n', '،').map { it.trim().take(MAX_LENGTH) }.filter { it.isNotEmpty() }.take(MAX_WORDS)

    fun encode(words: List<String>): String = words.joinToString("|")

    /** What the text field shows for a stored value. */
    fun display(stored: String?): String = parse(stored ?: DEFAULT).joinToString(" ").ifEmpty { parse(DEFAULT).joinToString(" ") }
}

private const val KEY_STYLE = "sky_style"
private const val KEY_WORDS = "sky_words"

// ANIMATION SLOT: replaced by preview tiles after merge
/**
 * The Animation section: a plain list of the six sky styles and the words the sky writes. It only writes the
 * `sky_style` and `sky_words` preferences ("settings" file); the background reads them.
 */
@Composable
fun AnimationSettings() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val p = LocalSettingsPalette.current
    var style by remember { mutableStateOf(SkyStyle.parse(prefs.getString(KEY_STYLE, null))) }
    var words by remember { mutableStateOf(SkyWords.display(prefs.getString(KEY_WORDS, null))) }

    SettingsCard {
        SkyStyle.entries.forEachIndexed { i, s ->
            if (i > 0) CardDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .selectable(selected = style == s, role = Role.RadioButton) { style = s; prefs.edit().putString(KEY_STYLE, s.name).apply() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.label, style = SettingsText.title(p))
                    Text(s.hint, style = SettingsText.sub(p))
                }
                RadioButton(
                    selected = style == s, onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = p.accent, unselectedColor = p.inkSoft),
                )
            }
        }
        CardDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Words in the sky", style = SettingsText.title(p))
            Text("1 to 3 words, up to 10 letters each, with a space between them. Used by Stars and words.", style = SettingsText.sub(p))
            Row(
                Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(p.control)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = words,
                    onValueChange = {
                        words = it
                        val parsed = SkyWords.parse(it)
                        // Nothing usable yet (the field is being retyped): keep what was stored.
                        if (parsed.isNotEmpty()) prefs.edit().putString(KEY_WORDS, SkyWords.encode(parsed)).apply()
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = p.ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
