package app.helsing85.finance.feature.transactions

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data class TransactionsRouteKey(val accountId: Long) : NavKey

/** Opens the editor on [transactionId], or on a new row in [accountId] when it is null. With [copy], on a new copy of it. */
@Serializable
data class TransactionEditorRouteKey(val accountId: Long, val transactionId: Long? = null, val copy: Boolean = false) : NavKey

/** Searches every account, or only [accountId] when it is given; with [filter], shows exactly a payee's or memo's lines. */
@Serializable
data class SearchRouteKey(val accountId: Long? = null, val filter: SearchFilter? = null) : NavKey

/** Opens the schedule editor on [scheduleId], or on a new schedule in [accountId] when it is null. With [copy], on a new copy of it. */
@Serializable
data class ScheduleEditorRouteKey(
    val accountId: Long,
    val scheduleId: Long? = null,
    val copy: Boolean = false,
    /** A new schedule made from this transaction. */
    val fromTransactionId: Long? = null,
) : NavKey

/** Opens the editor on a new transaction made from repetition [repetition] of [scheduleId], which falls on [date]. */
@Serializable
data class EnterRepetitionRouteKey(val scheduleId: Long, val repetition: Int, val date: String) : NavKey
