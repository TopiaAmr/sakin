package app.sakin.launcher.apps

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

data class AppEntry(
    val label: String,
    val packageName: String,
    val component: ComponentName,
) {
    /** Lower-cased, accent/diacritic-free label used for instant search (Latin + Arabic). */
    val searchKey: String = normalizeForSearch("$label ${packageName.substringAfterLast('.')}")
}

// Harakat, the dagger alif and tatweel, plus the invisible direction marks (LRM, RLM, Arabic letter mark) that
// copied text often carries.
private val arabicDiacritics = Regex("[\\u064B-\\u065F\\u0670\\u0640\\u200E\\u200F\\u061C]")
private val combiningMarks = Regex("\\p{Mn}+")

fun normalizeForSearch(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .replace(arabicDiacritics, "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        .replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي')

class AppRepository(private val context: Context) {

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    fun loadApps(): List<AppEntry> =
        launcherApps.getActivityList(null, Process.myUserHandle())
            .filter { it.componentName.packageName != context.packageName }
            .map { AppEntry(it.label.toString(), it.componentName.packageName, it.componentName) }
            .distinctBy { it.component }
            .sortedBy { it.label.lowercase() }

    fun icon(app: AppEntry, sizePx: Int = 144): ImageBitmap? {
        val key = app.component.flattenToShortString()
        iconCache[key]?.let { return it }
        val drawable = runCatching {
            launcherApps.getActivityList(app.packageName, Process.myUserHandle())
                .firstOrNull { it.componentName == app.component }
                ?.getIcon(0)
        }.getOrNull() ?: return null
        return drawable.toBitmap(sizePx).asImageBitmap().also { iconCache[key] = it }
    }

    /** Starts the app; false if it could not be started (uninstalled, disabled, refused). */
    fun launch(app: AppEntry): Boolean = try {
        launcherApps.startMainActivity(app.component, Process.myUserHandle(), null, null)
        true
    } catch (_: Exception) {
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
            if (intent == null) false else { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        } catch (_: Exception) { false }
    }

    fun openAppInfo(app: AppEntry) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Sends [text] to Claude as a new conversation via the app's share target. */
    fun askClaude(claudePackage: String, text: String): Boolean {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage(claudePackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent); true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

private fun Drawable.toBitmap(size: Int): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, size, size)
    draw(canvas)
    return bmp
}
