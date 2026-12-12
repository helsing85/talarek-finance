package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate

/** A line of an account as the reconcile screen sees it. */
data class ReconcileLine<K>(val key: K, val date: LocalDate, val amountMinor: Long, val status: TransactionStatus)

enum class ReconcileAction {
    /** Ticked lines become cleared, the others unreconciled: the bank has seen them, the statement not yet. */
    SETTLE,

    /** Ticked lines become reconciled, matched with a statement; the others stay as they are. */
    RECONCILE,
}

/**
 * What reconciling an account looks at: lines dated on or before [upTo] that are unreconciled or cleared. Reconciled
 * and void lines are done with.
 */
fun <K> linesToReconcile(lines: List<ReconcileLine<K>>, upTo: LocalDate): List<ReconcileLine<K>> =
    lines.filter { !it.date.isAfter(upTo) && (it.status == TransactionStatus.UNRECONCILED || it.status == TransactionStatus.CLEARED) }

/** Lines start ticked when they are already cleared, as in the old app. */
fun <K> initiallyTicked(lines: List<ReconcileLine<K>>): Set<K> =
    lines.filter { it.status == TransactionStatus.CLEARED }.map { it.key }.toSet()

/** The statuses [action] gives [lines], only where one changes. */
fun <K> reconcileChanges(lines: List<ReconcileLine<K>>, ticked: Set<K>, action: ReconcileAction): Map<K, TransactionStatus> =
    lines.mapNotNull { line ->
        val wanted = when (action) {
            ReconcileAction.SETTLE -> if (line.key in ticked) TransactionStatus.CLEARED else TransactionStatus.UNRECONCILED
            ReconcileAction.RECONCILE -> if (line.key in ticked) TransactionStatus.RECONCILED else line.status
        }
        if (wanted != line.status) line.key to wanted else null
    }.toMap()

/** The sum of the ticked lines among [shown], and nothing else, as in the old app (the user's decision, 2026-11-20). */
fun <K> tickedTotal(shown: List<ReconcileLine<K>>, ticked: Set<K>): Long =
    shown.filter { it.key in ticked }.sumOf { it.amountMinor }
