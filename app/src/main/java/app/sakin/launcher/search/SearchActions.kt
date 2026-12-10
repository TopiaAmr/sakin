package app.sakin.launcher.search

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.widget.Toast
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository

/**
 * Opens results. Every launch is wrapped (an app that is gone or a screen that does not exist never crashes Home) and
 * returns whether it worked, so the panel can stay open and say so when it did not.
 */
class SearchActions(
    private val context: Context,
    private val repo: AppRepository,
    private val claude: () -> AppEntry?,
    private val openInbox: (Long) -> Unit,
) {
    private val pm = context.packageManager

    fun open(t: Target): Boolean = when (t) {
        is Target.App -> repo.launch(t.app)
        is Target.Shortcut -> startShortcut(t)
        is Target.Contact -> openContactCard(t.id, t.lookupKey)
        is Target.Maps -> maps(t.query)
        is Target.Answer -> copy(t.copy)
        is Target.Inbox -> { openInbox(t.itemId); true }
        is Target.Setting -> openSetting(t.entry)
        is Target.Web -> web(t.query)
        is Target.Claude -> askClaude(t.query)
        Target.SakinSettings -> true // handled by the panel (it owns the navigation)
        Target.GrantContacts -> true // handled by the panel (it owns the permission launcher)
    }

    fun openContactCard(id: Long, lookupKey: String): Boolean = start(
        Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(id, lookupKey))
    )

    /** ACTION_DIAL opens the dialer with the number filled in; no CALL_PHONE permission, and nothing is dialled until you press call. */
    fun call(number: String) = start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))

    fun message(number: String) = start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

    fun whatsapp(number: String): Boolean {
        val digits = whatsappDigits(number) ?: return false
        val pkg = whatsappPackage()
        return start(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).apply { if (pkg != null) setPackage(pkg) })
    }

    fun whatsappPackage(): String? = WHATSAPP.firstOrNull { installed(it) }

    fun mapsInstalled() = installed(MAPS)

    fun directions(query: String) = start(
        Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(query)}")).setPackage(MAPS)
    )

    private fun maps(query: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(query)}"))
        if (installed(MAPS)) intent.setPackage(MAPS)
        return start(intent)
    }

    private fun web(query: String): Boolean {
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        return start(search) || start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")))
    }

    /** Same hand-off as the Claude card: the text goes to the Claude app's share target as a new conversation. */
    private fun askClaude(text: String): Boolean {
        val app = claude() ?: return false
        return repo.askClaude(app.packageName, text) || repo.launch(app)
    }

    private fun copy(text: String): Boolean = try {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sakin", text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
        true
    } catch (_: Exception) { false }

    private fun openSetting(e: SettingEntry): Boolean {
        if (e.availableOn(Build.VERSION.SDK_INT)) {
            val intent = Intent(e.action)
            if (e.ownApp) intent.data = Uri.parse("package:${context.packageName}")
            if (start(intent)) return true
        }
        return start(Intent(Settings.ACTION_SETTINGS))
    }

    private fun startShortcut(t: Target.Shortcut): Boolean = try {
        context.getSystemService(LauncherApps::class.java)
            .startShortcut(t.app.packageName, t.shortcutId, null, null, Process.myUserHandle())
        true
    } catch (_: Exception) { repo.launch(t.app) }

    /** Starts [intent] as a new task; false if nothing can handle it (or it was refused). */
    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: Exception) { false }

    private fun installed(pkg: String) = try { pm.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    /** wa.me wants the international number as digits only; see [WhatsAppNumber]. */
    private fun whatsappDigits(number: String): String? {
        val tm = context.getSystemService(TelephonyManager::class.java)
        return WhatsAppNumber.digits(number, tm?.simCountryIso, tm?.networkCountryIso) { n, iso ->
            try { PhoneNumberUtils.formatNumberToE164(n, iso) } catch (_: Exception) { null }
        }
    }

    private companion object {
        const val MAPS = "com.google.android.apps.maps"
        val WHATSAPP = listOf("com.whatsapp", "com.whatsapp.w4b")
    }
}
