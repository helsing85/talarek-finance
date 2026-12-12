package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.domain.report.ReportEntry
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.TransactionStatus
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * What reports count for this schedule's repetitions up to [last], built like a stored transaction's entries: the
 * template, or each split line, and the receiving side of each transfer. Repetitions waiting since before today count
 * on their own dates, as in the old app.
 */
fun Schedule.reportEntries(last: LocalDate, firstDayOfWeek: DayOfWeek): List<ReportEntry> =
    occurrences(firstDayOfWeek).takeWhile { it.date <= last }.flatMap { entriesOn(it.date) }.toList()

private fun Schedule.entriesOn(date: LocalDate): List<ReportEntry> {
    val t = template
    fun entry(
        splitId: SplitId?,
        accountId: AccountId,
        amountMinor: Long,
        categoryId: CategoryId?,
        projectId: ProjectId?,
        memo: String?,
        status: TransactionStatus,
        transferAccountId: AccountId?,
        received: Boolean,
    ) = ReportEntry(t.id, splitId, date, accountId, amountMinor, categoryId, projectId, t.payee, memo, status, transferAccountId, received, id)

    val sent = if (t.splits.isEmpty()) {
        listOf(entry(null, t.accountId, t.amountMinor, t.categoryId, t.projectId, t.memo, t.status, t.transfer?.targetAccountId, false))
    } else {
        t.splits.map { entry(it.id, t.accountId, it.amountMinor, it.categoryId, it.projectId, it.memo, t.status, it.transfer?.targetAccountId, false) }
    }
    val received = listOfNotNull(
        t.transfer?.let { entry(null, it.targetAccountId, it.targetAmountMinor, null, t.projectId, t.memo, it.status, t.accountId, true) },
    ) + t.splits.mapNotNull { split ->
        split.transfer?.let { entry(split.id, it.targetAccountId, it.targetAmountMinor, null, split.projectId, split.memo, it.status, t.accountId, true) }
    }
    return sent + received
}
