package app.sakin.launcher.search

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.widget.Toast
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import java.util.Locale

/** Opens results. Every launch is wrapped: an app that is gone or a screen that does not exist never crashes Home. */
class SearchActions(
    private val context: Context,
    private val repo: AppRepository,
    private val claude: () -> AppEntry?,
    private val openInbox: (Long) -> Unit,
) {
    private val pm = context.packageManager

    fun open(t: Target) {
        when (t) {
            is Target.App -> repo.launch(t.app)
            is Target.Shortcut -> startShortcut(t)
            is Target.Contact -> openContactCard(t.id, t.lookupKey)
            is Target.Maps -> maps(t.query)
            is Target.Answer -> copy(t.copy)
            is Target.Inbox -> openInbox(t.itemId)
            is Target.Setting -> openSetting(t.entry)
            is Target.Web -> web(t.query)
            is Target.Claude -> askClaude(t.query)
            Target.GrantContacts -> Unit // handled by the panel (it owns the permission launcher)
        }
    }

    fun openContactCard(id: Long, lookupKey: String) = start(
        Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(id, lookupKey))
    )

    /** ACTION_DIAL opens the dialer with the number filled in; no CALL_PHONE permission, and nothing is dialled until you press call. */
    fun call(number: String) = start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))

    fun message(number: String) = start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

    fun whatsapp(number: String) {
        val uri = Uri.parse("https://wa.me/${whatsappDigits(number)}")
        val pkg = whatsappPackage()
        start(Intent(Intent.ACTION_VIEW, uri).apply { if (pkg != null) setPackage(pkg) })
    }

    fun whatsappPackage(): String? = WHATSAPP.firstOrNull { installed(it) }

    fun mapsInstalled() = installed(MAPS)

    fun directions(query: String) = start(
        Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(query)}")).setPackage(MAPS)
    )

    private fun maps(query: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(query)}"))
        if (installed(MAPS)) intent.setPackage(MAPS)
        start(intent)
    }

    private fun web(query: String) {
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        if (!start(search)) start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")))
    }

    /** Same hand-off as the Claude card: the text goes to the Claude app's share target as a new conversation. */
    private fun askClaude(text: String) {
        val app = claude() ?: return
        if (!repo.askClaude(app.packageName, text)) repo.launch(app)
    }

    private fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sakin", text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun openSetting(e: SettingEntry) {
        val intent = Intent(e.action)
        if (e.ownApp) intent.data = Uri.parse("package:${context.packageName}")
        if (!start(intent)) start(Intent(Settings.ACTION_SETTINGS))
    }

    private fun startShortcut(t: Target.Shortcut) {
        try {
            context.getSystemService(LauncherApps::class.java)
                .startShortcut(t.app.packageName, t.shortcutId, null, null, Process.myUserHandle())
        } catch (_: Exception) { repo.launch(t.app) }
    }

    /** Starts [intent] as a new task; false if nothing can handle it (or it was refused). */
    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: Exception) { false }

    private fun installed(pkg: String) = try { pm.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    /** wa.me wants the international number as digits only: +20 100... or 0020 100... as is, a local 0100... made international. */
    private fun whatsappDigits(number: String): String {
        val plain = number.filter { it.isDigit() || it == '+' }
        if (plain.startsWith("+")) return plain.drop(1)
        if (plain.startsWith("00")) return plain.drop(2)
        val iso = context.getSystemService(TelephonyManager::class.java)?.let { it.networkCountryIso.ifEmpty { it.simCountryIso } }
            ?.ifEmpty { null } ?: Locale.getDefault().country
        val e164 = try { PhoneNumberUtils.formatNumberToE164(plain, iso.uppercase(Locale.ROOT)) } catch (_: Exception) { null }
        return (e164 ?: plain).filter { it.isDigit() }
    }

    private companion object {
        const val MAPS = "com.google.android.apps.maps"
        val WHATSAPP = listOf("com.whatsapp", "com.whatsapp.w4b")
    }
}
