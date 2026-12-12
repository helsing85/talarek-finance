package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.TransactionStatus
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * A coming repetition as one account sees it: the schedule's own transaction there, or money a scheduled transfer
 * brings in from [otherAccountId] ([incoming]). [amountMinor] is in the account's currency.
 */
data class AccountRepetition(
    val schedule: Schedule,
    val occurrence: Occurrence,
    val incoming: Boolean,
    val amountMinor: Long,
    /** The account on the other side of a transfer, if this is one. */
    val otherAccountId: AccountId?,
    /** What it is for, when that is one category: the template's, or its single split line's. */
    val categoryId: CategoryId?,
    /** The project: the template's, or the single split line's; on a receiving side, the sending line's. */
    val projectId: ProjectId? = null,
    /** The number of split lines on the account's own side; a split of one line counts as that line. */
    val splitLines: Int,
    /** The status the transaction will have on this account: the template's, or the receiving side's. */
    val status: TransactionStatus,
)

/**
 * The repetitions of [schedules] that touch [account], up to and including [last], soonest first. Repetitions waiting
 * since before today are included, as the old app's account list showed them.
 */
fun repetitionsIn(schedules: List<Schedule>, account: AccountId, last: LocalDate, firstDayOfWeek: DayOfWeek): List<AccountRepetition> =
    schedules.flatMap { schedule ->
        val t = schedule.template
        val oneLine = t.splits.singleOrNull()
        val ownTransfer = oneLine?.transfer ?: t.transfer
        // Each leg arriving elsewhere, with the project of the line that sends it.
        val arriving = listOfNotNull(t.transfer?.let { it to t.projectId }) + t.splits.mapNotNull { s -> s.transfer?.let { it to (s.projectId ?: t.projectId) } }
        schedule.occurrences(firstDayOfWeek).takeWhile { it.date <= last }.flatMap { occurrence ->
            buildList {
                if (t.accountId == account) {
                    add(
                        AccountRepetition(
                            schedule, occurrence, incoming = false, amountMinor = t.amountMinor,
                            otherAccountId = ownTransfer?.targetAccountId,
                            categoryId = oneLine?.categoryId ?: t.categoryId,
                            projectId = oneLine?.projectId ?: t.projectId,
                            splitLines = t.splits.size.takeIf { it > 1 } ?: 0,
                            status = t.status,
                        ),
                    )
                }
                arriving.filter { (leg, _) -> leg.targetAccountId == account }.forEach { (leg, project) ->
                    add(
                        AccountRepetition(
                            schedule, occurrence, incoming = true, amountMinor = leg.targetAmountMinor, otherAccountId = t.accountId,
                            categoryId = null, projectId = project, splitLines = 0, status = leg.status,
                        ),
                    )
                }
            }
        }.toList()
    }.sortedWith(compareBy({ it.occurrence.date }, { it.schedule.id.value }))
