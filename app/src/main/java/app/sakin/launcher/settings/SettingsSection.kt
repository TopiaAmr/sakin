package app.sakin.launcher.settings

/** The sections of the Settings screen, top to bottom. Search, the Home menu and "Download the model" scroll to one. */
enum class SettingsSection(val title: String) {
    HOME("Home"),
    ANIMATION("Animation"),
    CAPTURE("Capture & Tasks"),
    VOICE_AI("Voice & AI"),
    SEARCH("Search"),
    NEXT_MEETING("Next meeting"),
    EXPENSES("Expenses"),
    AI_TODAY("AI Today"),
    APPEARANCE("Appearance"),
    GESTURES("Gestures"),
    PRIVACY("Privacy"),
    ABOUT("About");

    companion object {
        fun parse(s: String?): SettingsSection? = entries.firstOrNull { it.name == s }
    }
}
