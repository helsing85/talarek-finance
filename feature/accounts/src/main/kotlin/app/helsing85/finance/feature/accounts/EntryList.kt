package app.helsing85.finance.feature.accounts

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What a list of entries (payees, memos) shows: the rows that match [filter] in the chosen order, which are chosen
 * while choosing ([selected], by key; null otherwise), and the rows about to be merged ([merging]).
 */
@Immutable
data class EntryListState<R>(
    val loading: Boolean = true,
    val filter: String = "",
    /** All rows match an empty filter. */
    val rows: List<R> = emptyList(),
    val selected: Set<String>? = null,
    /** The rows about to be merged, asking which name to keep, the most used first. */
    val merging: List<R>? = null,
    /** The most used first, rather than by name. */
    val byUse: Boolean = false,
    /** Z to A, or the least used first. */
    val reversed: Boolean = false,
)

/**
 * The filter, the choice and the merge question of a list of entries, shared by the payees and memos lists. It holds
 * no data of its own: the view model gives it the rows and the order, and does the writing. [matches] filters and puts
 * rows in name order; [mergeable] says whether the rows chosen make a merge.
 */
class EntryList<R>(
    private val key: (R) -> String,
    private val name: (R) -> String,
    private val uses: (R) -> Int,
    private val matches: (List<R>, String) -> List<R>,
    private val mergeable: (List<R>) -> Boolean,
) {
    private val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter.asStateFlow()
    private val _selected = MutableStateFlow<Set<String>?>(null)
    val selected: StateFlow<Set<String>?> = _selected.asStateFlow()
    private val _merging = MutableStateFlow<List<R>?>(null)
    val merging: StateFlow<List<R>?> = _merging.asStateFlow()

    /** The list as shown, from every row and the order chosen. */
    fun state(all: List<R>, filter: String, selected: Set<String>?, merging: List<R>?, byUse: Boolean, reversed: Boolean) =
        EntryListState(false, filter, sortedEntries(matches(all, filter), byUse, reversed, name, uses), selected, merging, byUse, reversed)

    fun filter(text: String) {
        _filter.value = text
    }

    fun start() {
        _selected.value = emptySet()
    }

    fun toggle(key: String) {
        _selected.value = _selected.value?.let { if (key in it) it - key else it + key }
    }

    fun stop() {
        _selected.value = null
    }

    /** Asks which name to keep, the most used first, when the rows chosen among [all] make a merge. */
    fun askToMerge(all: List<R>) {
        val keys = _selected.value ?: return
        _merging.value = all.filter { key(it) in keys }.sortedByDescending(uses).takeIf(mergeable)
    }

    /** The rows to merge, ending the question and the choice; null if there was no question. */
    fun takeMerge(): List<R>? {
        val rows = _merging.value ?: return null
        _merging.value = null
        _selected.value = null
        return rows
    }

    fun cancelMerge() {
        _merging.value = null
    }
}

/** A catalog change as an entry's dialog saves it: its result, or null when it failed, so the dialog says so. */
internal suspend fun catalogWrite(write: suspend () -> app.helsing85.finance.core.data.CatalogResult): app.helsing85.finance.core.data.CatalogResult? = try {
    write()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
