package app.sakin.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The keys of the "settings" SharedPreferences file that Settings owns. (`sky_style` and `sky_words` belong to the animation.) */
object SettingsKeys {
    const val FILE = "settings"
    const val HOME_APPS_VISIBLE = "home_apps_visible"
    const val HOME_QUICK_ACTIONS = "home_quick_actions"
    const val HOME_QUICK_ACTION_LABELS = "home_quick_action_labels"
    const val HOME_NEXT_MEETING = "home_next_meeting"
    const val HOME_TODAY = "home_today"
    const val LIVING_BG = "living_bg"
    const val REMINDERS = "reminders_enabled"
    const val FORCE_CPU = "force_cpu"
    const val GPU_FAILED = "gpu_failed"
    const val GPU_AUDIO_FAILED = "gpu_audio_failed"
    const val VOICE_CAPTURE = "voice_enabled"
    const val AI_CATEGORISE = "ai_categorise"
    const val SEARCH_CONTACTS = "search_contacts"
    const val SEARCH_MAPS = "search_maps"
    const val PAGE_EXPENSES = "page_expenses"
    const val TXN_NOTIFICATIONS = "txn_notifications"
    const val PAGE_AI_TODAY = "page_ai_today"
    const val THEME = "theme_mode"

    /** One-time hints that "Show hints again" brings back. */
    val HINT_FLAGS = listOf("home_apps_hint_shown", "search_contacts_dismissed", "next_meeting_prompt_dismissed")
}

/** Light / Dark follows the phone unless the owner picked one. */
enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    /** Whether the dark palette is in force, given what the phone says. */
    fun resolve(systemDark: Boolean): Boolean = when (this) { SYSTEM -> systemDark; LIGHT -> false; DARK -> true }

    companion object {
        fun parse(s: String?): ThemeMode = entries.firstOrNull { it.name == s } ?: SYSTEM
    }
}

/**
 * Every setting with its default; the defaults are exactly how Sakin behaved before Settings existed.
 * [from] reads a SharedPreferences map and is forgiving: a missing key or a value of the wrong type gives the default.
 */
data class SettingsValues(
    val homeAppsVisible: Boolean = false,
    val quickActions: Boolean = true,
    val quickActionLabels: Boolean = false,
    val nextMeeting: Boolean = true,
    val today: Boolean = true,
    val livingBackground: Boolean = true,
    val reminders: Boolean = true,
    val forceCpu: Boolean = false,
    /** Set by the engine when the GPU failed once; the CPU is used until the owner turns "Use GPU" on again. */
    val gpuFailed: Boolean = false,
    val voiceCapture: Boolean = true,
    val aiCategorisation: Boolean = true,
    val contactsInSearch: Boolean = true,
    val mapsInSearch: Boolean = true,
    val expensesPage: Boolean = true,
    val transactionNotifications: Boolean = true,
    val aiTodayPage: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
) {
    /** What "Use GPU" shows: on unless the owner turned it off or the GPU already failed. */
    val useGpu: Boolean get() = !forceCpu && !gpuFailed

    companion object {
        fun from(all: Map<String, *>): SettingsValues {
            fun b(key: String, default: Boolean) = all[key] as? Boolean ?: default
            val d = SettingsValues()
            return SettingsValues(
                homeAppsVisible = b(SettingsKeys.HOME_APPS_VISIBLE, d.homeAppsVisible),
                quickActions = b(SettingsKeys.HOME_QUICK_ACTIONS, d.quickActions),
                quickActionLabels = b(SettingsKeys.HOME_QUICK_ACTION_LABELS, d.quickActionLabels),
                nextMeeting = b(SettingsKeys.HOME_NEXT_MEETING, d.nextMeeting),
                today = b(SettingsKeys.HOME_TODAY, d.today),
                livingBackground = b(SettingsKeys.LIVING_BG, d.livingBackground),
                reminders = b(SettingsKeys.REMINDERS, d.reminders),
                forceCpu = b(SettingsKeys.FORCE_CPU, d.forceCpu),
                gpuFailed = b(SettingsKeys.GPU_FAILED, d.gpuFailed),
                voiceCapture = b(SettingsKeys.VOICE_CAPTURE, d.voiceCapture),
                aiCategorisation = b(SettingsKeys.AI_CATEGORISE, d.aiCategorisation),
                contactsInSearch = b(SettingsKeys.SEARCH_CONTACTS, d.contactsInSearch),
                mapsInSearch = b(SettingsKeys.SEARCH_MAPS, d.mapsInSearch),
                expensesPage = b(SettingsKeys.PAGE_EXPENSES, d.expensesPage),
                transactionNotifications = b(SettingsKeys.TXN_NOTIFICATIONS, d.transactionNotifications),
                aiTodayPage = b(SettingsKeys.PAGE_AI_TODAY, d.aiTodayPage),
                theme = ThemeMode.parse(all[SettingsKeys.THEME] as? String),
            )
        }
    }
}

/**
 * The one place the rest of Sakin reads settings: `SakinSettings.get(context).value.reminders`, or collect
 * [state] in a screen so it updates live. One instance per process; it follows the preferences file, so a change made
 * anywhere (even by the Gemma engine setting `gpu_failed`) reaches every screen.
 */
class SakinSettings private constructor(private val prefs: SharedPreferences) {
    private val _state = MutableStateFlow(SettingsValues.from(prefs.all))
    val state: StateFlow<SettingsValues> = _state.asStateFlow()
    val value: SettingsValues get() = _state.value

    // SharedPreferences holds listeners weakly, so this field keeps it alive.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reload() }
    init { prefs.registerOnSharedPreferenceChangeListener(listener) }

    private val _hintsEpoch = MutableStateFlow(0)
    /** Goes up each time [resetHints] runs, so screens that cached a hint flag read it again at once. */
    val hintsEpoch: StateFlow<Int> = _hintsEpoch.asStateFlow()

    private fun reload() { _state.value = SettingsValues.from(prefs.all) }

    fun putBoolean(key: String, v: Boolean) { prefs.edit().putBoolean(key, v).apply(); reload() }
    fun putString(key: String, v: String) { prefs.edit().putString(key, v).apply(); reload() }

    fun setTheme(mode: ThemeMode) = putString(SettingsKeys.THEME, mode.name)

    /** "Use GPU": off forces the CPU; on also forgives an earlier GPU failure so the engine tries again. */
    fun setUseGpu(on: Boolean) {
        val e = prefs.edit().putBoolean(SettingsKeys.FORCE_CPU, !on)
        if (on) e.putBoolean(SettingsKeys.GPU_FAILED, false).putBoolean(SettingsKeys.GPU_AUDIO_FAILED, false)
        e.apply()
        reload()
    }

    /** Brings back the hints that were shown or dismissed once. */
    fun resetHints() {
        val e = prefs.edit()
        SettingsKeys.HINT_FLAGS.forEach { e.remove(it) }
        e.apply()
        _hintsEpoch.value++
        reload()
    }

    companion object {
        @Volatile private var instance: SakinSettings? = null

        fun get(context: Context): SakinSettings = instance ?: synchronized(this) {
            instance ?: SakinSettings(context.applicationContext.getSharedPreferences(SettingsKeys.FILE, Context.MODE_PRIVATE))
                .also { instance = it }
        }
    }
}
