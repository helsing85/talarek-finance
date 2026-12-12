package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.domain.AmountInput
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.parseAmount
import app.helsing85.finance.core.domain.violationsOf
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransferLeg
import app.helsing85.finance.core.model.toDecimal
import java.time.LocalDate

enum class EntryKind {
    EXPENSE, INCOME, TRANSFER_TO, TRANSFER_FROM;

    val isTransfer get() = this == TRANSFER_TO || this == TRANSFER_FROM

    /** Money leaves the transaction's account. */
    val isOutgoing get() = this == EXPENSE || this == TRANSFER_TO
}

/** The fields shared by a whole transaction and by one split line. Amounts stay as typed, without a sign. */
data class EntryDraft(
    val key: Int,
    val kind: EntryKind = EntryKind.EXPENSE,
    val amountText: String = "",
    val categoryId: Long? = null,
    val projectId: Long? = null,
    val targetAccountId: Long? = null,
    val targetAmountText: String = "",
    val targetStatus: TransactionStatus = TransactionStatus.UNRECONCILED,
    val memo: String = "",
)

/**
 * With [lines], the transaction's own [main] holds its memo and the amount it is meant to total, which may be left empty.
 * Then its amount is what the lines add up to. Its kind says only whether that amount is an expense or an income.
 */
data class TransactionDraft(
    val id: Long? = null,
    val date: LocalDate,
    val accountId: Long,
    val payee: String = "",
    val status: TransactionStatus = TransactionStatus.UNRECONCILED,
    val main: EntryDraft = EntryDraft(key = 0),
    val lines: List<EntryDraft> = emptyList(),
) {
    val isSplit get() = lines.isNotEmpty()
}

enum class DraftField { AMOUNT, TARGET_ACCOUNT, TARGET_AMOUNT }

enum class FieldProblem { REQUIRED, NOT_A_NUMBER, TOO_MANY_DECIMALS, TOO_LARGE }

/** What is wrong with a draft, by entry key and field, and any rule the whole transaction breaks. */
data class DraftProblems(
    val fields: Map<Pair<Int, DraftField>, FieldProblem> = emptyMap(),
    val violations: Set<TransactionViolation> = emptySet(),
) {
    val isEmpty get() = fields.isEmpty() && violations.isEmpty()
}

sealed interface DraftCheck {
    data class Ready(val transaction: Transaction) : DraftCheck

    data class Problems(val problems: DraftProblems) : DraftCheck
}

/** The next free entry key in [draft]. */
private fun nextKey(draft: TransactionDraft) = (draft.lines.map { it.key } + draft.main.key).max() + 1

fun AccountOverviewRow.currency() = Currency(CurrencyCode(currencyCode), exponent)

private fun Currency.text(minor: Long): String = app.helsing85.finance.core.domain.typedDecimal(toDecimal(minor).abs())

/** The draft that shows [transaction] as it is. [accounts] must hold every account it refers to. */
fun draftOf(transaction: Transaction, accounts: Map<Long, AccountOverviewRow>): TransactionDraft {
    val own = accounts.getValue(transaction.accountId.value).currency()

    fun entry(key: Int, amount: Long, category: CategoryId?, project: ProjectId?, leg: TransferLeg?, memo: String?): EntryDraft {
        val positive = amount > 0
        return EntryDraft(
            key = key,
            kind = when {
                leg != null && (amount < 0 || (amount == 0L && leg.targetAmountMinor >= 0)) -> EntryKind.TRANSFER_TO
                leg != null -> EntryKind.TRANSFER_FROM
                positive -> EntryKind.INCOME
                else -> EntryKind.EXPENSE
            },
            amountText = own.text(amount),
            categoryId = category?.value,
            projectId = project?.value,
            targetAccountId = leg?.targetAccountId?.value,
            targetAmountText = leg?.let { accounts.getValue(it.targetAccountId.value).currency().text(it.targetAmountMinor) }.orEmpty(),
            targetStatus = leg?.status ?: transaction.status,
            memo = memo.orEmpty(),
        )
    }

    val isSplit = transaction.splits.isNotEmpty()
    return TransactionDraft(
        id = transaction.id.value,
        date = transaction.date,
        accountId = transaction.accountId.value,
        payee = transaction.payee.orEmpty(),
        status = transaction.status,
        main = if (isSplit) {
            // The project stays, unseen: a split's projects are on its lines, but an imported row may have its own.
            EntryDraft(
                key = 0,
                kind = if (transaction.amountMinor > 0) EntryKind.INCOME else EntryKind.EXPENSE,
                amountText = own.text(transaction.amountMinor),
                projectId = transaction.projectId?.value,
                memo = transaction.memo.orEmpty(),
            )
        } else {
            entry(0, transaction.amountMinor, transaction.categoryId, transaction.projectId, transaction.transfer, transaction.memo)
        },
        lines = transaction.splits.mapIndexed { index, split ->
            entry(index + 1, split.amountMinor, split.categoryId, split.projectId, split.transfer, split.memo)
        },
    )
}

/** Checks [draft] and builds the transaction it describes, using the rules every save must pass. */
fun checkDraft(draft: TransactionDraft, accounts: Map<Long, AccountOverviewRow>): DraftCheck {
    val fields = mutableMapOf<Pair<Int, DraftField>, FieldProblem>()
    // An account can only go missing if the database was replaced while editing.
    val ownAccount = accounts[draft.accountId]
        ?: return DraftCheck.Problems(DraftProblems(mapOf((draft.main.key to DraftField.AMOUNT) to FieldProblem.REQUIRED)))
    val own = ownAccount.currency()

    fun amount(entry: EntryDraft, text: String, currency: Currency, field: DraftField): Long? =
        when (val parsed = parseAmount(text, currency)) {
            is AmountInput.Valid -> parsed.minor
            AmountInput.Empty -> null.also { fields[entry.key to field] = FieldProblem.REQUIRED }
            AmountInput.NotANumber -> null.also { fields[entry.key to field] = FieldProblem.NOT_A_NUMBER }
            AmountInput.TooManyDecimals -> null.also { fields[entry.key to field] = FieldProblem.TOO_MANY_DECIMALS }
            AmountInput.TooLarge -> null.also { fields[entry.key to field] = FieldProblem.TOO_LARGE }
        }

    /** The signed amount and the transfer leg of [entry], or nulls when a field has a problem. */
    fun read(entry: EntryDraft): Pair<Long, TransferLeg?>? {
        val size = amount(entry, entry.amountText, own, DraftField.AMOUNT)
        val signed = size?.let { if (entry.kind.isOutgoing) -it else it }
        if (!entry.kind.isTransfer) return signed?.let { it to null }

        val target = entry.targetAccountId?.let(accounts::get)
        if (target == null) fields[entry.key to DraftField.TARGET_ACCOUNT] = FieldProblem.REQUIRED
        val targetMinor: Long? = when {
            target == null -> null
            target.currencyCode == ownAccount.currencyCode -> signed?.let { -it }
            else -> amount(entry, entry.targetAmountText, target.currency(), DraftField.TARGET_AMOUNT)
                ?.let { if (entry.kind.isOutgoing) it else -it }
        }
        if (signed == null || target == null || targetMinor == null) return null
        return signed to TransferLeg(AccountId(target.id), targetMinor, entry.targetStatus)
    }

    val main = if (draft.isSplit) null else read(draft.main)
    val stated = if (draft.isSplit && draft.main.amountText.isNotBlank()) {
        amount(draft.main, draft.main.amountText, own, DraftField.AMOUNT)?.let { if (draft.main.kind.isOutgoing) -it else it }
    } else {
        null
    }
    val splits = draft.lines.map { line ->
        read(line)?.let { (amount, leg) ->
            Split(
                id = SplitId(0),
                categoryId = line.categoryId.takeUnless { line.kind.isTransfer }?.let(::CategoryId),
                projectId = line.projectId?.let(::ProjectId),
                amountMinor = amount,
                memo = line.memo.trim().ifEmpty { null },
                transfer = leg,
            )
        }
    }
    if (fields.isNotEmpty()) return DraftCheck.Problems(DraftProblems(fields))

    val mainEntry = draft.main
    val transaction = Transaction(
        id = draft.id?.let(::TransactionId) ?: TransactionId.NEW,
        date = draft.date,
        accountId = AccountId(draft.accountId),
        categoryId = mainEntry.categoryId.takeUnless { draft.isSplit || mainEntry.kind.isTransfer }?.let(::CategoryId),
        projectId = mainEntry.projectId?.let(::ProjectId),
        payee = draft.payee.trim().ifEmpty { null },
        amountMinor = main?.first ?: stated ?: splits.sumOf { it!!.amountMinor },
        memo = mainEntry.memo.trim().ifEmpty { null },
        status = draft.status,
        splits = splits.filterNotNull(),
        transfer = main?.second,
    )
    val violations = violationsOf(transaction) { CurrencyCode(accounts.getValue(it.value).currencyCode) }
    return if (violations.isEmpty()) DraftCheck.Ready(transaction) else DraftCheck.Problems(DraftProblems(violations = violations))
}

/** The signed amount of [line], or null while it is empty or cannot be read. */
fun signedLine(line: EntryDraft, currency: Currency): Long? =
    (parseAmount(line.amountText, currency) as? AmountInput.Valid)?.minor?.let { if (line.kind.isOutgoing) -it else it }

/** The signed total of the lines that have an amount so far, or null while one of them cannot be read. */
fun linesTotal(draft: TransactionDraft, currency: Currency): Long? {
    var total = 0L
    for (line in draft.lines) {
        if (line.amountText.isBlank()) continue
        total += signedLine(line, currency) ?: return null
    }
    return total
}

/** The signed amount the split's lines have yet to reach, or null if no amount is stated or something cannot be read. */
fun remainingOfSplit(draft: TransactionDraft, currency: Currency): Long? {
    if (!draft.isSplit || draft.main.amountText.isBlank()) return null
    val stated = signedLine(draft.main, currency) ?: return null
    return linesTotal(draft, currency)?.let { stated - it }
}

/**
 * What remains as a person reads it: positive while the lines have not reached the stated amount, negative once they
 * have gone past it, whether the split is an expense or an income. Null when [remainingOfSplit] is.
 */
fun remainingToShow(draft: TransactionDraft, currency: Currency): Long? =
    remainingOfSplit(draft, currency)?.let { if (draft.main.kind.isOutgoing) -it else it }

/**
 * In a transfer between currencies, the other account's amount at [rateText] of its currency for one unit of this
 * account's: [amountText] times the rate, rounded half up to the other currency's smallest unit. The amounts stay what
 * is stored; the rate only fills one in. Null while either cannot be read.
 */
fun otherAmountAt(amountText: String, rateText: String, own: Currency, other: Currency): String? {
    val amount = parseAmount(amountText, own) as? AmountInput.Valid ?: return null
    val rate = app.helsing85.finance.core.domain.parseRate(rateText) ?: return null
    val value = java.math.BigDecimal.valueOf(amount.minor, own.exponent).multiply(rate).setScale(other.exponent, java.math.RoundingMode.HALF_UP)
    return app.helsing85.finance.core.domain.typedDecimal(value)
}

/** The rate the two amounts of a transfer between currencies make, other units for one of this account's, or null. */
fun rateBetween(amountText: String, otherText: String, own: Currency, other: Currency): java.math.BigDecimal? {
    val amount = (parseAmount(amountText, own) as? AmountInput.Valid)?.minor?.takeIf { it != 0L } ?: return null
    val otherMinor = (parseAmount(otherText, other) as? AmountInput.Valid)?.minor ?: return null
    return java.math.BigDecimal.valueOf(otherMinor, other.exponent)
        .divide(java.math.BigDecimal.valueOf(amount, own.exponent), 6, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
}

/**
 * Settles the remaining amount as tapping it does (the user's rule, 2026-11-20). With a line open for editing, its key
 * [target], that line takes the difference; a line pushed past zero turns around, from expense to income or the other
 * way. With no line open, the lines are not being edited, so the whole transaction's amount becomes what they add up
 * to. Null when there is nothing to settle or something cannot be read.
 */
fun fillRemaining(draft: TransactionDraft, currency: Currency, target: Int?): TransactionDraft? {
    remainingOfSplit(draft, currency)?.takeIf { it != 0L } ?: return null
    if (target == null) {
        val total = linesTotal(draft, currency) ?: return null
        val kind = when {
            total < 0 -> EntryKind.EXPENSE
            total > 0 -> EntryKind.INCOME
            else -> draft.main.kind
        }
        return updateEntry(draft, draft.main.key) { it.copy(kind = kind, amountText = currency.text(total)) }
    }
    val remaining = remainingOfSplit(draft, currency) ?: return null
    val line = draft.lines.firstOrNull { it.key == target } ?: return null
    val current = if (line.amountText.isBlank()) 0L else signedLine(line, currency) ?: return null
    val wanted = current + remaining
    val outgoing = when {
        wanted < 0 -> true
        wanted > 0 -> false
        else -> line.kind.isOutgoing
    }
    val kind = when {
        outgoing == line.kind.isOutgoing -> line.kind
        line.kind == EntryKind.EXPENSE -> EntryKind.INCOME
        line.kind == EntryKind.INCOME -> EntryKind.EXPENSE
        line.kind == EntryKind.TRANSFER_TO -> EntryKind.TRANSFER_FROM
        else -> EntryKind.TRANSFER_TO
    }
    return updateEntry(draft, line.key) { it.copy(kind = kind, amountText = currency.text(wanted)) }
}

/** A new row made from [draft]: dated [today] and not yet checked against any statement. */
fun copyOf(draft: TransactionDraft, today: LocalDate): TransactionDraft {
    fun EntryDraft.fresh() = copy(targetStatus = TransactionStatus.UNRECONCILED)
    return draft.copy(
        id = null,
        date = today,
        status = TransactionStatus.UNRECONCILED,
        main = draft.main.fresh(),
        lines = draft.lines.map { it.fresh() },
    )
}

/**
 * Each side of a transfer has its own status, and a void sender drops only the sending side from balances. Voiding one
 * side without the other is rarely meant, so going to or from Void takes the receiving sides along. They stay on screen
 * and can still be changed one by one.
 */
fun withStatus(draft: TransactionDraft, status: TransactionStatus): TransactionDraft {
    val voidChanged = (status == TransactionStatus.VOID) != (draft.status == TransactionStatus.VOID)
    fun EntryDraft.follow() = if (voidChanged) copy(targetStatus = status) else this
    return draft.copy(status = status, main = draft.main.follow(), lines = draft.lines.map { it.follow() })
}

/** Becomes a split. The amount stays where it was typed, and the rest of what was entered moves to the first line. */
fun toSplit(draft: TransactionDraft): TransactionDraft {
    if (draft.isSplit) return draft
    val outgoing = draft.main.kind.isOutgoing
    return draft.copy(
        main = EntryDraft(
            key = draft.main.key,
            kind = if (outgoing) EntryKind.EXPENSE else EntryKind.INCOME,
            amountText = draft.main.amountText,
            memo = draft.main.memo,
        ),
        lines = listOf(draft.main.copy(key = nextKey(draft), amountText = "", memo = "")),
    )
}

fun withKind(entry: EntryDraft, kind: EntryKind, status: TransactionStatus): EntryDraft {
    if (kind == entry.kind) return entry
    return entry.copy(kind = kind, targetStatus = if (entry.kind.isTransfer) entry.targetStatus else status)
}

private fun newLine(draft: TransactionDraft, key: Int, kind: EntryKind) =
    EntryDraft(key = key, kind = if (kind.isOutgoing) EntryKind.EXPENSE else EntryKind.INCOME, targetStatus = draft.status)

fun addLine(draft: TransactionDraft): TransactionDraft =
    draft.copy(lines = draft.lines + newLine(draft, nextKey(draft), draft.main.kind))

/**
 * Puts a copy of the line [key] right after it, with everything typed so far. A transfer's other side is a new row
 * there, so it starts from the transaction's status, as on any new line.
 */
fun copyLine(draft: TransactionDraft, key: Int): TransactionDraft {
    val index = draft.lines.indexOfFirst { it.key == key }
    if (index < 0) return draft
    val copied = draft.lines[index].copy(key = nextKey(draft), targetStatus = draft.status)
    return draft.copy(lines = draft.lines.subList(0, index + 1) + copied + draft.lines.subList(index + 1, draft.lines.size))
}

/**
 * Removing the last line ends the split: what is left is a plain row with the amount at the top, and the line's
 * category, project and memo move up to it, so becoming a split and back changes nothing. An empty memo on the line
 * leaves the top one. A transfer line takes its account up too, as a transfer the same way as the amount's sign.
 */
fun removeLine(draft: TransactionDraft, key: Int): TransactionDraft {
    val removed = draft.lines.firstOrNull { it.key == key } ?: return draft
    val left = draft.lines - removed
    if (left.isNotEmpty()) return draft.copy(lines = left)
    val main = draft.main
    val kind = when {
        !removed.kind.isTransfer -> main.kind
        main.kind.isOutgoing -> EntryKind.TRANSFER_TO
        else -> EntryKind.TRANSFER_FROM
    }
    return draft.copy(
        lines = emptyList(),
        main = main.copy(
            kind = kind,
            categoryId = removed.categoryId,
            projectId = removed.projectId,
            memo = removed.memo.ifBlank { main.memo },
            targetAccountId = removed.targetAccountId.takeIf { kind.isTransfer },
            // The other side's amount belongs to the line's amount, so it moves only if the two amounts are the same.
            targetAmountText = removed.targetAmountText.takeIf { kind.isTransfer && removed.amountText == main.amountText }.orEmpty(),
            targetStatus = if (kind.isTransfer) removed.targetStatus else main.targetStatus,
        ),
    )
}

fun updateEntry(draft: TransactionDraft, key: Int, change: (EntryDraft) -> EntryDraft): TransactionDraft =
    if (key == draft.main.key) {
        draft.copy(main = change(draft.main))
    } else {
        draft.copy(lines = draft.lines.map { if (it.key == key) change(it) else it })
    }
