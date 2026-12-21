package com.savefordidine.app

import android.app.Application
import android.content.res.Resources
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** A short message at the bottom of the screen, with "Undo" when it can be undone. */
class Message(val text: (Resources) -> String, val undo: (() -> Unit)? = null)

/** Number of items in each place of the library. */
data class Counts(val all: Int = 0, val inbox: Int = 0, val trash: Int = 0, val groups: Map<String, Int> = emptyMap())

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = getApplication<App>()
    private val library get() = app.library.value

    /** Kept when Android stops the application in the background. */
    private val saving = saved.getStateFlow("filter", "{}")
    val filter: StateFlow<Filter> = saving.map(::filterOf).stateIn(viewModelScope, SharingStarted.Eagerly, filterOf(saving.value))

    val items: StateFlow<List<Item>?> = combine(app.library, filter, ::Pair)
        .flatMapLatest { (library, filter) -> library.items.matching(filter.query()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val groups: StateFlow<List<Group>> = app.library.flatMapLatest { it.groups.all() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val counts: StateFlow<Counts> = app.library.flatMapLatest { library ->
        combine(library.items.counts(), library.items.trashCount()) { counts, trash ->
            val groups = counts.mapNotNull { c -> c.groupId?.let { it to c.count } }.toMap()
            Counts(counts.sumOf { it.count }, counts.find { it.groupId == null }?.count ?: 0, trash, groups)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Counts())

    var chosen by mutableStateOf<Set<String>>(emptySet())
        private set
    var message by mutableStateOf<Message?>(null)

    /** A change that needs the server is on its way. */
    var busy by mutableStateOf(false)
        private set

    fun show(filter: Filter) {
        saved["filter"] = filter.toJson()
        chosen = emptySet()
    }

    fun search(words: String) = show(filter.value.copy(words = words))

    fun select(id: String) {
        chosen = if (id in chosen) chosen - id else chosen + id
    }

    fun selectAll() {
        chosen = items.value.orEmpty().map { it.id }.toSet()
    }

    fun clearSelection() {
        chosen = emptySet()
    }

    // --- Changes made on the phone first, sent afterwards

    private fun change(ids: Collection<String>, then: () -> Message?, how: (Item) -> Item) {
        viewModelScope.launch {
            library.change(ids, how)
            SyncWorker.start(app)
            chosen = emptySet()
            message = then()
        }
    }

    fun delete(ids: Collection<String>) {
        val now = System.currentTimeMillis()
        change(ids, {
            Message({ it.getQuantityString(R.plurals.deleted_count, ids.size, ids.size) }) { restore(ids, false) }
        }) { if (it.deletedAt == null) it.copy(deletedAt = now) else it }
    }

    fun restore(ids: Collection<String>, tell: Boolean = true) =
        change(ids, {
            if (tell) Message({ it.getQuantityString(R.plurals.restored_count, ids.size, ids.size) }) else null
        }) { it.copy(deletedAt = null) }

    fun move(ids: Collection<String>, group: Group?) =
        change(ids, {
            Message({
                val name = group?.name ?: it.getString(R.string.inbox)
                it.getQuantityString(R.plurals.moved_count, ids.size, ids.size, name)
            })
        }) { it.copy(groupId = group?.id) }

    fun edit(id: String, title: String, note: String, groupId: String?) =
        change(listOf(id), { null }) {
            it.copy(title = title.trim().ifEmpty { null }, note = note.trim().ifEmpty { null }, groupId = groupId)
        }

    fun addLink(text: String): Boolean {
        val link = findLink(text) ?: return false
        viewModelScope.launch {
            val outcome = library.saveLink(link, currentGroup())
            SyncWorker.start(app)
            message = Message({
                it.getString(
                    when (outcome) {
                        Saved.NEW -> R.string.saved
                        Saved.KNOWN -> R.string.already_saved
                        Saved.RESTORED -> R.string.restored
                    },
                )
            })
        }
        return true
    }

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var count = 0
            for (uri in uris) {
                try {
                    library.saveImage(uri, currentGroup())
                    count++
                } catch (e: IOException) {
                    Log.w("Library", "image refused: ${e.javaClass.simpleName}")
                }
            }
            SyncWorker.start(app)
            val failed = uris.size - count
            message = Message({ resources ->
                val saved = resources.getQuantityString(R.plurals.saved_images, count, count)
                val refused = resources.getQuantityString(R.plurals.refused_images, failed, failed)
                listOfNotNull(saved.takeIf { count > 0 }, refused.takeIf { failed > 0 }).joinToString(" ")
            })
        }
    }

    private fun currentGroup() = filter.value.group?.takeIf { group -> groups.value.any { it.id == group } }

    // --- Changes that need the server

    /** [done] runs when it worked; otherwise the message says why. */
    fun online(done: () -> Unit = {}, action: suspend (Remote, Sync) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                app.online(action)
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Library", "failed: $e")
                message = Message({ it.getString(problemText(e)) })
            } finally {
                busy = false
            }
        }
    }

    fun addGroup(name: String, moving: Collection<String> = emptyList(), done: () -> Unit) = online(done) { api, _ ->
        val group = groupOf(api.send("POST", "/groups", JSONObject().put("name", name)))
        library.groups.put(group)
        if (moving.isNotEmpty()) move(moving, group)
    }

    fun renameGroup(group: Group, name: String, done: () -> Unit) = online(done) { api, _ ->
        api.send("PATCH", "/groups/${group.id}", JSONObject().put("name", name))
    }

    fun deleteGroup(group: Group) = online { api, _ ->
        api.send("DELETE", "/groups/${group.id}")
        if (filter.value.group == group.id) show(Filter())
    }

    fun moveGroup(group: Group, by: Int) {
        val order = groups.value.toMutableList()
        val from = order.indexOf(group)
        val to = from + by
        if (from < 0 || to !in order.indices) return
        order.add(to, order.removeAt(from))
        online { api, _ -> api.send("PUT", "/groups/order", JSONObject().put("ids", JSONArray(order.map { it.id }))) }
    }

    fun emptyTrash(done: () -> Unit) = online(done) { api, sync ->
        sync.send() // a deletion made here must reach the server first
        api.send("DELETE", "/trash")
    }
}

/** The words for a failure. */
fun problemText(e: Exception): Int = when {
    e is ApiError && e.code == "GROUP_EXISTS" -> R.string.error_group_exists
    e is ApiError && e.code == "NOT_FOUND" -> R.string.error_not_found
    e is SignedOut -> R.string.session_ended
    e is IOException -> R.string.error_offline
    else -> R.string.error_failed
}
