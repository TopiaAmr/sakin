package app.sakin.launcher.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sakin.launcher.ambient.SkyPrefs
import app.sakin.launcher.ambient.SkyStyle
import app.sakin.launcher.ambient.SkyStylePicker
import app.sakin.launcher.ambient.SkyWords
import app.sakin.launcher.settings.SakinSettings
import kotlinx.coroutines.delay

/**
 * The words in the field, ready for storing: split on spaces, commas or `|`, then cleaned and capped by [SkyWords] (the one
 * place that sanitizes). Null when nothing usable was typed, so a half-retyped field never overwrites the stored words.
 */
internal fun wordsFromInput(text: String): String? {
    val parts = text.split(Regex("[\\s,|،]+")).filter { it.isNotBlank() }
    return if (parts.isEmpty()) null else SkyWords.encode(parts)
}

private const val WORDS_DEBOUNCE_MS = 600L

/**
 * The Animation section: live preview tiles for the six sky styles and, for "Written in the stars", the words it writes.
 * It only writes `sky_style` and `sky_words`; the background follows them.
 */
@Composable
fun AnimationSettings() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(SkyPrefs.FILE, Context.MODE_PRIVATE) }
    val p = LocalSettingsPalette.current
    val living = SakinSettings.get(context).state.collectAsStateWithLifecycle().value.livingBackground
    var style by remember { mutableStateOf(SkyStyle.parse(prefs.getString(SkyPrefs.KEY_STYLE, null))) }
    val storedWords = remember { SkyWords.parse(prefs.getString(SkyPrefs.KEY_WORDS, null)) }
    var text by remember { mutableStateOf(storedWords.joinToString(" ")) }
    var words by remember { mutableStateOf(storedWords) }

    fun commit() {
        val raw = wordsFromInput(text) ?: return
        if (raw == prefs.getString(SkyPrefs.KEY_WORDS, null)) return
        prefs.edit().putString(SkyPrefs.KEY_WORDS, raw).apply()
        words = SkyWords.parse(raw)
    }
    // Typing is written 600 ms after it stops (each new word samples a bitmap), or at once on Done.
    LaunchedEffect(text) { delay(WORDS_DEBOUNCE_MS); commit() }

    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            Column(Modifier.alpha(if (living) 1f else 0.45f)) {
                SkyStylePicker(
                    selected = style,
                    onSelect = { style = it; prefs.edit().putString(SkyPrefs.KEY_STYLE, it.name).apply() },
                    words = words,
                )
            }
            Text(
                style.label, style = SettingsText.title(p),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
            if (!living) Text("Turn on Living background to use these", style = SettingsText.sub(p), modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        if (style == SkyStyle.STARS_WORDS) {
            CardDivider()
            Column(Modifier.fillMaxWidth().alpha(if (living) 1f else 0.45f).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Words in the sky", style = SettingsText.title(p))
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(p.control)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = text, onValueChange = { text = it },
                        singleLine = true,
                        textStyle = TextStyle(color = p.ink, fontSize = 16.sp),
                        cursorBrush = SolidColor(p.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Up to 3 words · Arabic works too", style = SettingsText.sub(p), modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
