package app.sakin.launcher.search

import android.provider.Settings

/** One phone setting that Search can open. [action] is a `Settings.ACTION_*` string; [ownApp] adds `package:<Sakin>`. */
data class SettingEntry(
    val id: String,
    val title: String,
    /** English and Arabic words that should find it, besides the title. */
    val keywords: List<String>,
    val action: String,
    val ownApp: Boolean = false,
    /** The lowest Android version that has [action]; older phones open main Settings instead. */
    val minSdk: Int = 0,
) {
    fun availableOn(sdk: Int) = sdk >= minSdk

    private val keys: List<String> by lazy { (listOf(title) + keywords).map(Matching::norm) }

    /** Best score of the query against the title and keywords; 0 if it does not match. */
    fun score(q: String): Int {
        if (q.length < 2) return 0
        var best = 0
        keys.forEachIndexed { i, k ->
            val tier = Matching.tier(k, q).let { if (it == Matching.INITIALS) 0 else it }
            // The title counts a little more than a keyword.
            val s = Matching.score(tier) - if (i == 0) 0 else 50
            if (tier > 0 && s > best) best = s
        }
        return best
    }
}

/** The phone settings Search knows about. Each opens its own screen and falls back to main Settings if that fails. */
object SettingsTable {
    // Not in the public SDK; phones that lack them fall back to main Settings when the intent does not resolve.
    private const val TETHER = "android.settings.TETHER_SETTINGS"

    val entries: List<SettingEntry> = listOf(
        SettingEntry("wifi", "Wi-Fi", listOf("wifi", "wireless", "internet", "network", "واي فاي", "وايفاي", "انترنت", "شبكة"), Settings.ACTION_WIFI_SETTINGS),
        SettingEntry("bluetooth", "Bluetooth", listOf("pair", "headphones", "بلوتوث", "بلوتث"), Settings.ACTION_BLUETOOTH_SETTINGS),
        SettingEntry("mobile_data", "Mobile data", listOf("cellular", "data", "sim", "network", "بيانات", "داتا", "نت", "شريحة"), Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
        SettingEntry("data_usage", "Data usage", listOf("data saver", "consumption", "استهلاك البيانات", "استهلاك الباقة"), Settings.ACTION_DATA_USAGE_SETTINGS),
        SettingEntry("hotspot", "Hotspot", listOf("tethering", "share internet", "هوت سبوت", "نقطة اتصال", "مشاركة الانترنت"), TETHER),
        SettingEntry("battery", "Battery", listOf("power", "charging", "usage", "بطارية", "البطارية", "شحن"), android.content.Intent.ACTION_POWER_USAGE_SUMMARY),
        SettingEntry("battery_saver", "Battery saver", listOf("power saving", "low power", "توفير الطاقة", "توفير البطارية"), Settings.ACTION_BATTERY_SAVER_SETTINGS),
        SettingEntry("display", "Display", listOf("screen", "dark mode", "theme", "font size", "timeout", "شاشة", "الشاشة", "عرض", "وضع داكن"), Settings.ACTION_DISPLAY_SETTINGS),
        SettingEntry("brightness", "Brightness", listOf("dim", "auto brightness", "سطوع", "السطوع", "اضاءة", "إضاءة"), Settings.ACTION_DISPLAY_SETTINGS),
        SettingEntry("sound", "Sound", listOf("volume", "ringtone", "vibration", "media", "صوت", "الصوت", "رنين", "نغمة", "اهتزاز"), Settings.ACTION_SOUND_SETTINGS),
        SettingEntry("dnd", "Do Not Disturb", listOf("dnd", "silent", "focus", "quiet", "عدم الازعاج", "عدم الإزعاج", "صامت", "هادئ"), Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS),
        SettingEntry("notifications", "Notifications", listOf("alerts", "badges", "اشعارات", "إشعارات", "الاشعارات"), Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS, minSdk = 33),
        SettingEntry("apps", "Apps", listOf("applications", "uninstall", "permissions", "تطبيقات", "التطبيقات"), Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
        SettingEntry("storage", "Storage", listOf("space", "memory", "free up", "cache", "تخزين", "التخزين", "مساحة", "ذاكرة"), Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        SettingEntry("location", "Location", listOf("gps", "maps", "موقع", "الموقع", "تحديد الموقع"), Settings.ACTION_LOCATION_SOURCE_SETTINGS),
        SettingEntry("security", "Security", listOf("lock", "pin", "password", "fingerprint", "face unlock", "امان", "أمان", "الامان", "قفل", "بصمة", "رمز"), Settings.ACTION_SECURITY_SETTINGS),
        SettingEntry("privacy", "Privacy", listOf("permissions", "camera access", "microphone access", "خصوصية", "الخصوصية", "اذونات", "أذونات"), Settings.ACTION_PRIVACY_SETTINGS),
        SettingEntry("accessibility", "Accessibility", listOf("talkback", "magnification", "color correction", "اتاحة", "إتاحة", "امكانية الوصول", "إمكانية الوصول"), Settings.ACTION_ACCESSIBILITY_SETTINGS),
        SettingEntry("date_time", "Date & time", listOf("clock", "timezone", "time zone", "24 hour", "تاريخ", "التاريخ", "وقت", "الوقت", "توقيت"), Settings.ACTION_DATE_SETTINGS),
        SettingEntry("language", "Language", listOf("locale", "region", "keyboard", "لغة", "اللغة", "اللغات"), Settings.ACTION_LOCALE_SETTINGS),
        SettingEntry("developer", "Developer options", listOf("developer", "adb", "usb debugging", "خيارات المطور", "المطور"), Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        SettingEntry("about", "About phone", listOf("device info", "imei", "android version", "model", "build number", "حول الهاتف", "معلومات الجهاز", "عن الهاتف"), Settings.ACTION_DEVICE_INFO_SETTINGS),
        SettingEntry("nfc", "NFC", listOf("tap to pay", "contactless", "اتصال قريب"), Settings.ACTION_NFC_SETTINGS),
        SettingEntry("airplane", "Airplane mode", listOf("flight mode", "offline", "وضع الطيران", "الطيران", "طيران"), Settings.ACTION_AIRPLANE_MODE_SETTINGS),
        SettingEntry("vpn", "VPN", listOf("virtual private network", "proxy", "في بي ان"), Settings.ACTION_VPN_SETTINGS),
        SettingEntry("default_apps", "Default apps", listOf("default browser", "default launcher", "التطبيقات الافتراضية", "افتراضي", "الافتراضية"), Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        SettingEntry("home_app", "Home app", listOf("launcher", "home screen", "الشاشة الرئيسية", "لانشر"), Settings.ACTION_HOME_SETTINGS),
        SettingEntry("sakin", "Sakin app info", listOf("sakin", "launcher", "ساكن"), Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ownApp = true),
    )

    fun byId(id: String): SettingEntry? = entries.firstOrNull { it.id == id }

    /** The best [max] settings for a normalized query, best first. */
    fun search(q: String, max: Int = 3): List<Pair<SettingEntry, Int>> =
        entries.map { it to it.score(q) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<SettingEntry, Int>> { it.second }.thenBy { it.first.title })
            .take(max)
}
