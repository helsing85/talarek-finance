package app.helsing85.finance.feature.datatools

import androidx.compose.runtime.Immutable
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.FileTransaction
import java.time.LocalDate

/**
 * What the import review says about a file before anything is written: how many transactions and over which dates,
 * the accounts it names that are already here and those it would make, and its first transactions as read, so that
 * a wrong encoding or date order shows. What would be skipped as already here is known only by writing, so the
 * result message says it.
 */
@Immutable
data class ImportOverview(
    val count: Int,
    val first: LocalDate?,
    val last: LocalDate?,
    val known: List<String>,
    val new: List<String>,
    val sample: List<FileTransaction>,
) {
    /** Transactions after the [sample]. */
    val more: Int get() = count - sample.size
}

/** How many transactions the review shows as read. */
const val SAMPLE_SIZE = 5

/** Every account a file names, in its definitions or its transactions and transfers, once each, ignoring case. */
fun namedAccounts(contents: FileContents): List<String> =
    (contents.accounts.map { it.name } + contents.transactions.flatMap { t ->
        listOfNotNull(t.account, t.transferAccount) + t.lines.mapNotNull { it.transferAccount }
    }).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

/** [named] accounts that are not among [existing] names, ignoring case. */
fun newAccounts(named: List<String>, existing: List<String>): List<String> {
    val known = existing.map { it.lowercase() }.toSet()
    return named.filter { it.lowercase() !in known }
}

fun importOverview(contents: FileContents, named: List<String>, new: List<String>): ImportOverview {
    val dates = contents.transactions.map { it.date }
    val newKeys = new.map { it.lowercase() }.toSet()
    return ImportOverview(
        count = contents.transactions.size,
        first = dates.minOrNull(),
        last = dates.maxOrNull(),
        known = named.filter { it.lowercase() !in newKeys },
        new = new,
        sample = contents.transactions.take(SAMPLE_SIZE),
    )
}
