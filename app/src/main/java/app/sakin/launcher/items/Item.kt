package app.sakin.launcher.items

// Pure Kotlin (no android.* imports) so TimeParser and its tests run on the plain JVM.

/** A Note is only something to remember; a Task can be completed and may have a time. */
enum class ItemKind { NOTE, TASK }

/** How the Item was captured. Typed text is always saved word for word. */
enum class ItemSource { TYPED, VOICE }

/** Anything saved by a Capture. [doneAt] is only ever set on Tasks; a Done Task is deleted after 30 days. */
data class Item(
    val id: Long,
    val kind: ItemKind,
    val text: String,
    val createdAt: Long,
    val dueAt: Long? = null,
    val doneAt: Long? = null,
    /** Audio of a Voice capture (absolute path, or relative to filesDir); deleted after 7 days. */
    val recordingPath: String? = null,
    val source: ItemSource = ItemSource.TYPED,
) {
    val isTask get() = kind == ItemKind.TASK
    val isDone get() = kind == ItemKind.TASK && doneAt != null
}

/** An Item that has not been saved yet. Pass a list of these to [ItemStore.add]. */
data class NewItem(
    val kind: ItemKind,
    val text: String,
    /** Only kept for Tasks. Epoch millis. */
    val dueAt: Long? = null,
    val recordingPath: String? = null,
    val source: ItemSource = ItemSource.TYPED,
)
