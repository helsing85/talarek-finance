package app.helsing85.finance.core.data

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn

/**
 * Reads that several screens wait for, shared app-wide: the first screen to ask reads, and the next gets the last value
 * at once and then follows changes. A read keeps following changes for [keepMillis] after its last screen goes, and its
 * last value stays after that, shown at once while a fresh read runs. Without a [scope], as in tests, nothing is shared.
 */
class SharedFlows(private val scope: CoroutineScope?, private val keepMillis: Long = 10 * 60_000L) {
    private val flows = ConcurrentHashMap<Any, Flow<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T> share(key: Any, make: () -> Flow<T>): Flow<T> {
        val scope = scope ?: return make()
        return flows.getOrPut(key) { make().shareIn(scope, SharingStarted.WhileSubscribed(keepMillis), replay = 1) } as Flow<T>
    }
}
