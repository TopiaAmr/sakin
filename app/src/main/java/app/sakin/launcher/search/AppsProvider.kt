package app.sakin.launcher.search

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import app.sakin.launcher.apps.AppEntry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Installed apps, matched like the drawer (prefix > word start > contains > initials, Latin and Arabic), with apps you
 * open often a little higher. For the best matches it also lists the app's launcher shortcuts.
 */
class AppsProvider(
    private val context: Context,
    private val apps: () -> List<AppEntry>,
    /** The drawer's "frequent" list, most likely first. */
    private val frequent: () -> List<AppEntry>,
) : SearchProvider {

    override suspend fun search(q: SearchQuery): List<SearchResult> {
        val freq = frequent().map { it.packageName }
        val scored = apps().mapNotNull { app ->
            val tier = Matching.tier(app.searchKey, q.norm)
            if (tier == 0) return@mapNotNull null
            val bonus = freq.indexOf(app.packageName).let { if (it < 0) 0 else (BONUS_STEPS - it).coerceAtLeast(0) * 10 }
            Scored(app, tier, Matching.score(tier) + bonus)
        }.sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.app.label.lowercase() }).take(MAX_APPS)

        val out = ArrayList<SearchResult>(scored.size)
        var shortcutsLeft = MAX_SHORTCUTS
        for ((i, s) in scored.withIndex()) {
            out += SearchResult("app:${s.app.component.flattenToShortString()}", Section.APPS, s.app.label, null, s.score, Target.App(s.app))
            // Shortcuts only for the first two apps and only when the name really matched (not just initials).
            if (i < 2 && s.tier >= Matching.WORD_START && shortcutsLeft > 0) {
                currentCoroutineContext().ensureActive()
                for ((j, sc) in shortcutsOf(s.app).take(shortcutsLeft.coerceAtMost(2)).withIndex()) {
                    out += SearchResult("shortcut:${s.app.packageName}/${sc.id}", Section.APPS, sc.title, s.app.label,
                        s.score - 1 - j, Target.Shortcut(s.app, sc.id))
                    shortcutsLeft--
                }
            }
        }
        return out
    }

    private class Scored(val app: AppEntry, val tier: Int, val score: Int)
    private class ShortcutRow(val id: String, val title: String)

    /** Sakin is the default home app, so it may ask; if it may not (or the app has none), there are no rows. */
    private fun shortcutsOf(app: AppEntry): List<ShortcutRow> = try {
        val la = context.getSystemService(LauncherApps::class.java)
        val query = LauncherApps.ShortcutQuery().setPackage(app.packageName).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
        )
        la.getShortcuts(query, Process.myUserHandle()).orEmpty()
            .filter { it.isEnabled }
            .mapNotNull { s -> (s.shortLabel ?: s.longLabel)?.toString()?.takeIf { it.isNotBlank() }?.let { ShortcutRow(s.id, it) } }
            .distinctBy { it.id }
    } catch (_: Exception) { emptyList() } // SecurityException when not the default home app, and anything odd

    private companion object {
        const val MAX_APPS = 6
        const val MAX_SHORTCUTS = 4
        const val BONUS_STEPS = 6
    }
}
