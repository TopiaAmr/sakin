package app.sakin.launcher.items

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Items for the launcher's pages (Inbox, Today on Home). Saving from the Claude card goes through here too. */
class ItemsViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ItemStore.get(app)

    val items: StateFlow<List<Item>> = store.items.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** A request to scroll to the Inbox (from a reminder notification). Buffered until the UI collects it. */
    private val inboxRequests = Channel<Unit>(Channel.CONFLATED)
    val showInbox = inboxRequests.receiveAsFlow()
    fun requestInbox() { inboxRequests.trySend(Unit) }

    init { ItemMaintenance.start(app) }

    fun save(item: NewItem) = save(listOf(item))
    fun save(items: List<NewItem>) { viewModelScope.launch { store.add(items) } }
    fun edit(id: Long, kind: ItemKind, text: String, dueAt: Long?) { viewModelScope.launch { store.edit(id, kind, text, dueAt) } }
    fun setDone(item: Item, done: Boolean) { viewModelScope.launch { store.setDone(item.id, done) } }
    fun purgeRecording(item: Item) { viewModelScope.launch { store.purgeRecording(item) } }

    // ------------------------------------------------------------ delete with Undo

    private val _undo = MutableStateFlow<Item?>(null)

    /** The Item deleted last, while it can still be brought back (the Inbox shows an Undo bar for it). */
    val undo: StateFlow<Item?> = _undo
    private var commitJob: Job? = null

    /**
     * Deletes the Item now and keeps it restorable for [UNDO_MS]. The final step (removing its Recording file)
     * is timed on an application-wide scope, so it still happens if the Inbox page or the activity goes away first.
     */
    fun delete(item: Item) {
        commitNow() // an earlier pending delete becomes final
        _undo.value = item
        enqueue { store.delete(item.id) }
        commitJob = APP_SCOPE.launch { delay(UNDO_MS); finish(item) }
    }

    fun undoDelete() {
        val item = _undo.value ?: return
        commitJob?.cancel(); commitJob = null
        _undo.value = null
        enqueue { store.restore(item) }
    }

    private fun commitNow() {
        commitJob?.cancel(); commitJob = null
        _undo.value?.let(::finish)
    }

    private fun finish(item: Item) {
        _undo.compareAndSet(item, null)
        enqueue { store.purgeRecording(item) }
    }

    private fun enqueue(op: suspend () -> Unit) { OPS.trySend(op) }

    private companion object {
        const val UNDO_MS = 5_000L
        val APP_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Delete, Undo and purge run one after the other, in the order the owner did them. */
        val OPS = Channel<suspend () -> Unit>(Channel.UNLIMITED).also { ch ->
            APP_SCOPE.launch { for (op in ch) runCatching { op() } }
        }
    }
}
