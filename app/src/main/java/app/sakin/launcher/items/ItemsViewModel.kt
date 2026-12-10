package app.sakin.launcher.items

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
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
    fun update(item: Item) { viewModelScope.launch { store.update(item) } }
    fun setDone(item: Item, done: Boolean) { viewModelScope.launch { store.setDone(item.id, done) } }
    fun delete(item: Item) { viewModelScope.launch { store.delete(item.id) } }
    fun restore(item: Item) { viewModelScope.launch { store.restore(item) } }
    fun purgeRecording(item: Item) { viewModelScope.launch { store.purgeRecording(item) } }
}
