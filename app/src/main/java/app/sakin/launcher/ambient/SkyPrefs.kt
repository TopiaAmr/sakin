package app.sakin.launcher.ambient

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** What the home background draws. The enum names are the stored values of the `sky_style` setting. */
enum class SkyStyle(val label: String) {
    STARS_WORDS("Written in the stars"),
    SOLAR("Solar system"),
    AURORA("Aurora"),
    CONSTELLATIONS("Constellations"),
    GRADIENT("Calm gradient"),
    OFF("Off");

    companion object {
        val DEFAULT = STARS_WORDS

        /** Unknown or missing values mean the default scene. */
        fun parse(raw: String?): SkyStyle = entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

/** The words the sky writes (`sky_words`: `Topia|Asia`). Pure, so it can be unit tested. */
object SkyWords {
    const val DEFAULT_RAW = "Topia|Asia"
    val DEFAULT = listOf("Topia", "Asia")
    const val MAX_WORDS = 3
    const val MAX_LENGTH = 10
    const val SEPARATOR = '|'

    /** One word cleaned up: control characters dropped, trimmed, at most [MAX_LENGTH] characters (never splitting one). */
    fun sanitizeWord(word: String): String {
        val clean = word.filterNot { it.isISOControl() || it == SEPARATOR }.trim()
        val count = clean.codePointCount(0, clean.length)
        if (count <= MAX_LENGTH) return clean
        return clean.substring(0, clean.offsetByCodePoints(0, MAX_LENGTH)).trim()
    }

    /** Splits on `|`, sanitizes each, drops empties, keeps the first [MAX_WORDS]; falls back to [DEFAULT]. */
    fun parse(raw: String?): List<String> {
        val words = (raw ?: DEFAULT_RAW).split(SEPARATOR).map(::sanitizeWord).filter { it.isNotEmpty() }.take(MAX_WORDS)
        return words.ifEmpty { DEFAULT }
    }

    /** Sanitizes a list the way [parse] would and joins it for storing. */
    fun encode(words: List<String>): String = words.map(::sanitizeWord).filter { it.isNotEmpty() }.take(MAX_WORDS)
        .ifEmpty { DEFAULT }.joinToString(SEPARATOR.toString())
}

/**
 * The background's settings as Compose state, kept current while it is remembered: it listens to the
 * `settings` SharedPreferences, so a change made on the Settings screen shows on Home at once.
 */
@Stable
class SkyPrefs internal constructor(private val prefs: SharedPreferences) {
    var style by mutableStateOf(SkyStyle.DEFAULT); private set
    var words by mutableStateOf(SkyWords.DEFAULT); private set
    var livingBg by mutableStateOf(true); private set

    /** `living_bg = false` means OFF whatever `sky_style` says. */
    val effectiveStyle: SkyStyle get() = if (livingBg) style else SkyStyle.OFF

    init { reload() }

    internal fun reload() {
        val s = SkyStyle.parse(prefs.getString(KEY_STYLE, null)); if (s != style) style = s
        val w = SkyWords.parse(prefs.getString(KEY_WORDS, null)); if (w != words) words = w
        val l = prefs.getBoolean(KEY_LIVING, true); if (l != livingBg) livingBg = l
    }

    internal val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KEY_STYLE || key == KEY_WORDS || key == KEY_LIVING) reload()
    }

    companion object {
        const val FILE = "settings"
        const val KEY_STYLE = "sky_style"
        const val KEY_WORDS = "sky_words"
        const val KEY_LIVING = "living_bg"
    }
}

/** [SkyPrefs] for the current composition; the listener is registered while it is on screen and removed after. */
@Composable
fun rememberSkyPrefs(): SkyPrefs {
    val context = LocalContext.current
    val prefs = remember(context) { context.applicationContext.getSharedPreferences(SkyPrefs.FILE, Context.MODE_PRIVATE) }
    val sky = remember(prefs) { SkyPrefs(prefs) }
    DisposableEffect(sky) {
        prefs.registerOnSharedPreferenceChangeListener(sky.listener) // SharedPreferences holds it weakly; `sky` keeps it alive
        sky.reload() // anything changed between creation and registration
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(sky.listener) }
    }
    return sky
}
