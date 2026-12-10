package app.sakin.launcher.quickactions

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** One-tap Quick actions on Home. The owner picks up to [MAX] of these (long-press the row). */
enum class QuickAction(val id: String, val label: String) {
    SCAN_QR("scan_qr", "Scan QR"),
    POMODORO("pomodoro", "Pomodoro 25 min"),
    CLIPBOARD_CLAUDE("clipboard_claude", "Clipboard → Claude"),
    ADD_EXPENSE("add_expense", "Add expense"),
    TEAMS("teams", "Teams call / meeting"),
    FLASHLIGHT("flashlight", "Flashlight"),
    HOTSPOT("hotspot", "Hotspot"),
    OUTLOOK_EMAIL("outlook_email", "New Outlook email");

    companion object {
        const val MAX = 5
        val DEFAULT = listOf(SCAN_QR, POMODORO, CLIPBOARD_CLAUDE, ADD_EXPENSE)
    }
}

/** Saved set: comma-separated ids in order. Null (never edited) gives the default set; unknown ids are dropped. */
internal fun parseQuickActions(saved: String?): List<QuickAction> {
    if (saved == null) return QuickAction.DEFAULT
    val byId = QuickAction.entries.associateBy { it.id }
    return saved.split(',').mapNotNull { byId[it.trim()] }.distinct().take(QuickAction.MAX)
}

internal fun serializeQuickActions(actions: List<QuickAction>): String = actions.joinToString(",") { it.id }

/** True for text a browser can open (QR codes often hold plain text, Wi-Fi configs, etc.). */
internal fun isWebLink(text: String): Boolean {
    val t = text.trim()
    return (t.startsWith("http://", true) || t.startsWith("https://", true)) && t.none { it.isWhitespace() }
}

object QuickActions {
    private const val PREFS = "settings"
    private const val KEY = "quick_actions"
    const val TEAMS_PACKAGE = "com.microsoft.teams"
    const val OUTLOOK_PACKAGE = "com.microsoft.office.outlook"

    fun load(context: Context): List<QuickAction> =
        parseQuickActions(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, actions: List<QuickAction>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, serializeQuickActions(actions)).apply()
    }

    /** Whether the phone can do [action] at all; the editor shows the others disabled. */
    fun isAvailable(context: Context, action: QuickAction): Boolean = when (action) {
        QuickAction.TEAMS -> context.packageManager.getLaunchIntentForPackage(TEAMS_PACKAGE) != null
        QuickAction.OUTLOOK_EMAIL -> context.packageManager.getLaunchIntentForPackage(OUTLOOK_PACKAGE) != null ||
            context.packageManager.resolveActivity(mailIntent(), 0) != null
        QuickAction.FLASHLIGHT -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) && torchCameraId(context) != null
        else -> true
    }

    fun perform(
        context: Context, action: QuickAction, repo: AppRepository, claude: AppEntry?,
        onQrResult: (String) -> Unit, onAddExpense: () -> Unit,
    ) {
        when (action) {
            QuickAction.SCAN_QR -> scanQr(context, onQrResult)
            QuickAction.POMODORO -> startPomodoro(context)
            QuickAction.CLIPBOARD_CLAUDE -> clipboardToClaude(context, repo, claude)
            QuickAction.ADD_EXPENSE -> onAddExpense()
            QuickAction.TEAMS -> openTeams(context)
            QuickAction.FLASHLIGHT -> toggleTorch(context)
            QuickAction.HOTSPOT -> openHotspotSettings(context)
            QuickAction.OUTLOOK_EMAIL -> newEmail(context)
        }
    }

    // ── Scan QR: Google's code scanner needs no camera permission; it downloads its module on first use. ──
    private fun scanQr(context: Context, onResult: (String) -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { barcode -> barcode.rawValue?.takeIf { it.isNotBlank() }?.let(onResult) }
            .addOnFailureListener { toast(context, "Couldn't open the QR scanner") }
        // Cancelling is not an error: nothing to do.
    }

    // ── Pomodoro: the Clock app starts a 25-minute timer without showing its UI. ──
    private fun startPomodoro(context: Context) {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, 25 * 60)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Pomodoro")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            toast(context, "Pomodoro started · 25 min")
        } catch (_: ActivityNotFoundException) {
            toast(context, "No clock app can start a timer")
        } catch (_: SecurityException) {
            toast(context, "Couldn't start the timer")
        }
    }

    private fun clipboardToClaude(context: Context, repo: AppRepository, claude: AppEntry?) {
        val clip = context.getSystemService(ClipboardManager::class.java)
            .primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        when {
            claude == null -> toast(context, "Claude isn't installed")
            clip.isBlank() -> toast(context, "Clipboard is empty")
            else -> if (!repo.askClaude(claude.packageName, clip)) repo.launch(claude)
        }
    }

    private fun openTeams(context: Context) {
        val pm = context.packageManager
        val newMeeting = Intent(Intent.ACTION_VIEW, Uri.parse("https://teams.microsoft.com/l/meeting/new"))
            .setPackage(TEAMS_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(newMeeting)
        } catch (_: ActivityNotFoundException) {
            val launch = pm.getLaunchIntentForPackage(TEAMS_PACKAGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch == null) toast(context, "Teams isn't installed") else context.startActivity(launch)
        }
    }

    private fun openHotspotSettings(context: Context) {
        // Apps can't switch the hotspot on; open the tethering page (or the network settings if a phone lacks it).
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            context.startActivity(Intent("android.settings.TETHER_SETTINGS").addFlags(flags))
        } catch (_: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(flags)) }
        }
    }

    private fun mailIntent() = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))

    private fun newEmail(context: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            context.startActivity(mailIntent().setPackage(OUTLOOK_PACKAGE).addFlags(flags))
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(mailIntent().addFlags(flags))
            } catch (_: ActivityNotFoundException) {
                toast(context, "No email app found")
            }
        }
    }

    // ── Flashlight ──
    fun torchCameraId(context: Context): String? = runCatching {
        val cm = context.getSystemService(CameraManager::class.java)
        cm.cameraIdList.firstOrNull { id ->
            val c = cm.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    /** Last torch state reported by the system; [TorchWatcher] keeps it fresh while Home is shown. */
    @Volatile var torchOn = false

    private fun toggleTorch(context: Context) {
        val id = torchCameraId(context) ?: return toast(context, "No flashlight on this phone")
        runCatching {
            context.getSystemService(CameraManager::class.java).setTorchMode(id, !torchOn)
        }.onFailure { toast(context, "Couldn't switch the flashlight") }
    }

    private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

/** Registers for torch changes so the Flashlight button can show on/off; call [stop] when done. */
class TorchWatcher(private val context: Context, private val onChange: (Boolean) -> Unit) {
    private val cm = context.getSystemService(CameraManager::class.java)
    private val cameraId = QuickActions.torchCameraId(context)
    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id != cameraId) return
            QuickActions.torchOn = enabled; onChange(enabled)
        }
        override fun onTorchModeUnavailable(id: String) {
            if (id == cameraId) { QuickActions.torchOn = false; onChange(false) }
        }
    }

    fun start() { if (cameraId != null) runCatching { cm.registerTorchCallback(callback, null) } }
    fun stop() { runCatching { cm.unregisterTorchCallback(callback) } }
}
