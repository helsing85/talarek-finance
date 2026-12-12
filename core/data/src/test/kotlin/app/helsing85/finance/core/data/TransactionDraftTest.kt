package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.RECONCILED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class TransactionDraftTest {
    private val day = LocalDate.of(2026, 3, 15)

    private fun account(id: Long, code: String, exponent: Int = 2) =
        id to AccountOverviewRow(id, 0, false, "Account $id", "Bank", code, exponent, 0)

    private val accounts = mapOf(account(1, "PLN"), account(2, "PLN"), account(3, "EUR"), account(4, "JPY", 0), account(5, "KWD", 3))

    private fun row(amount: Long = -1234) = Transaction(
        TransactionId(7), day, AccountId(1), CategoryId(1), ProjectId(2), "Shop", amount, "Memo", CLEARED,
    )

    private fun split(id: Long, amount: Long, leg: TransferLeg? = null) =
        Split(SplitId(id), if (leg == null) CategoryId(1) else null, ProjectId(2), amount, "Line $id", leg)

    private fun ready(draft: TransactionDraft) = (checkDraft(draft, accounts) as DraftCheck.Ready).transaction

    private fun problems(draft: TransactionDraft) = (checkDraft(draft, accounts) as DraftCheck.Problems).problems

    private fun new(main: EntryDraft) = TransactionDraft(date = day, accountId = 1, main = main)

    @Test
    fun `every kind of stored row survives opening and saving unchanged`() {
        val rows = listOf(
            row(-1234),
            row(1234),
            row(0),
            row(-1234).copy(payee = null, memo = null, categoryId = null, projectId = null),
            row(-500).copy(categoryId = null, transfer = TransferLeg(AccountId(2), 500, RECONCILED)),
            row(500).copy(categoryId = null, transfer = TransferLeg(AccountId(2), -500, VOID)),
            row(-4000).copy(categoryId = null, transfer = TransferLeg(AccountId(3), 900, UNRECONCILED)),
            row(4000).copy(categoryId = null, transfer = TransferLeg(AccountId(3), -900, CLEARED)),
            row(-4000).copy(categoryId = null, transfer = TransferLeg(AccountId(4), 75000, CLEARED)),
            row(-4000).copy(categoryId = null, transfer = TransferLeg(AccountId(5), 12345, CLEARED)),
            row(-250).copy(
                categoryId = null,
                splits = listOf(
                    split(0, -100),
                    split(0, 50),
                    split(0, -100, TransferLeg(AccountId(2), 100, VOID)),
                    split(0, -100, TransferLeg(AccountId(3), 25, CLEARED)),
                ),
            ),
            row(-100).copy(categoryId = null, projectId = null, splits = listOf(split(0, -100))),
        )
        rows.forEach { row -> assertThat(ready(draftOf(row, accounts))).isEqualTo(row) }
    }

    @Test
    fun `a typed expense and income get their signs`() {
        val expense = ready(new(EntryDraft(0, EntryKind.EXPENSE, "12,50", categoryId = 1)))
        assertThat(expense.amountMinor).isEqualTo(-1250)
        assertThat(expense.id).isEqualTo(TransactionId.NEW)
        assertThat(ready(new(EntryDraft(0, EntryKind.INCOME, "12.50"))).amountMinor).isEqualTo(1250)
    }

    @Test
    fun `a same-currency transfer needs one amount and ignores a leftover other one`() {
        val draft = new(EntryDraft(0, EntryKind.TRANSFER_TO, "10", targetAccountId = 2, targetAmountText = "999", categoryId = 1))
        val transfer = ready(draft)
        assertThat(transfer.amountMinor).isEqualTo(-1000)
        assertThat(transfer.transfer!!.targetAmountMinor).isEqualTo(1000)
        assertThat(transfer.categoryId).isNull()
    }

    @Test
    fun `a cross-currency transfer reads each amount in its own currency`() {
        val draft = new(EntryDraft(0, EntryKind.TRANSFER_TO, "10.50", targetAccountId = 5, targetAmountText = "1.234"))
        val transfer = ready(draft)
        assertThat(transfer.amountMinor).isEqualTo(-1050)
        assertThat(transfer.transfer!!.targetAmountMinor).isEqualTo(1234)
        val tooPrecise = draft.copy(main = draft.main.copy(targetAccountId = 4))
        assertThat(problems(tooPrecise).fields).containsExactly(0 to DraftField.TARGET_AMOUNT, FieldProblem.TOO_MANY_DECIMALS)
    }

    @Test
    fun `problems name the field and the line they are on`() {
        assertThat(problems(new(EntryDraft(0))).fields).containsExactly(0 to DraftField.AMOUNT, FieldProblem.REQUIRED)
        assertThat(problems(new(EntryDraft(0, amountText = "x"))).fields).containsExactly(0 to DraftField.AMOUNT, FieldProblem.NOT_A_NUMBER)
        assertThat(problems(new(EntryDraft(0, EntryKind.TRANSFER_TO, "1"))).fields).containsExactly(0 to DraftField.TARGET_ACCOUNT, FieldProblem.REQUIRED)
        val split = addLine(addLine(toSplit(new(EntryDraft(0)))))
        val keys = split.lines.map { it.key }
        assertThat(problems(split).fields.keys).containsExactly(keys[0] to DraftField.AMOUNT, keys[1] to DraftField.AMOUNT, keys[2] to DraftField.AMOUNT)
    }

    @Test
    fun `breaking a rule is reported`() {
        val toItself = new(EntryDraft(0, EntryKind.TRANSFER_TO, "1", targetAccountId = 1))
        assertThat(problems(toItself).violations).containsExactly(TransactionViolation.TRANSFER_TO_SAME_ACCOUNT)
        val zeroReceived = new(EntryDraft(0, EntryKind.TRANSFER_TO, "1", targetAccountId = 3, targetAmountText = "0"))
        assertThat(problems(zeroReceived).violations).containsExactly(TransactionViolation.TRANSFER_SIGNS_NOT_OPPOSITE)
    }

    private val pln get() = accounts.getValue(1).currency()

    private fun splitOf(total: String, kind: EntryKind = EntryKind.EXPENSE) = toSplit(new(EntryDraft(0, kind, total, categoryId = 1, projectId = 2, memo = "Top")))

    private fun TransactionDraft.line(index: Int, change: (EntryDraft) -> EntryDraft) = updateEntry(this, lines[index].key, change)

    @Test
    fun `becoming a split leaves the amount at the top and moves the rest to one empty line`() {
        val draft = splitOf("10")
        assertThat(draft.main.amountText).isEqualTo("10")
        assertThat(draft.main.categoryId).isNull()
        assertThat(draft.main.projectId).isNull()
        assertThat(draft.main.memo).isEqualTo("Top")
        val line = draft.lines.single()
        assertThat(line.amountText).isEmpty()
        assertThat(line.categoryId).isEqualTo(1)
        assertThat(line.projectId).isEqualTo(2)
        assertThat(line.memo).isEmpty()
    }

    @Test
    fun `an empty line is an error, even if it is the only one and something remains`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "2.50") })
        assertThat(remainingOfSplit(draft, pln)).isEqualTo(-750)
        assertThat(problems(draft).fields).containsExactly(draft.lines[1].key to DraftField.AMOUNT, FieldProblem.REQUIRED)
    }

    @Test
    fun `lines that reach the amount save with it`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "2.50") }).line(1) { it.copy(amountText = "7.50") }
        val saved = ready(draft)
        assertThat(saved.amountMinor).isEqualTo(-1000)
        assertThat(saved.categoryId).isNull()
        assertThat(saved.splits.map { it.amountMinor }).containsExactly(-250L, -750L).inOrder()
        assertThat(saved.splits[0].categoryId).isEqualTo(CategoryId(1))
    }

    @Test
    fun `a line of the other kind counts against the amount`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "12") }).line(1) { it.copy(kind = EntryKind.INCOME, amountText = "2") }
        assertThat(ready(draft).splits.map { it.amountMinor }).containsExactly(-1200L, 200L).inOrder()
    }

    @Test
    fun `what remains reads positive until the lines go past the amount, for expense and income alike`() {
        listOf(EntryKind.EXPENSE, EntryKind.INCOME).forEach { kind ->
            fun shown(lineText: String) =
                remainingToShow(splitOf("100", kind).line(0) { it.copy(kind = kind, amountText = lineText) }, pln)
            assertThat(shown("30")).isEqualTo(7000)
            assertThat(shown("100")).isEqualTo(0)
            assertThat(shown("120")).isEqualTo(-2000)
        }
        assertThat(remainingToShow(splitOf(""), pln)).isNull()
    }

    @Test
    fun `changing a split's top amount between expense and income keeps its lines and changes only its sign`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "4") }).line(1) { it.copy(amountText = "6") }
        assertThat(ready(draft).amountMinor).isEqualTo(-1000)
        val income = updateEntry(draft, draft.main.key) { withKind(it, EntryKind.INCOME, draft.status) }
        assertThat(income.lines).isEqualTo(draft.lines)
        assertThat(income.main.amountText).isEqualTo("10")
        assertThat(signedLine(income.main, pln)).isEqualTo(1000)
        assertThat(remainingToShow(income, pln)).isEqualTo(2000)
    }

    @Test
    fun `an income split keeps its sign`() {
        val saved = ready(splitOf("10", EntryKind.INCOME).line(0) { it.copy(amountText = "10") })
        assertThat(saved.amountMinor).isEqualTo(1000)
        assertThat(saved.splits.single().amountMinor).isEqualTo(1000)
    }

    @Test
    fun `lines that miss the stated amount are refused instead of changing it`() {
        val draft = splitOf("10").line(0) { it.copy(amountText = "3") }
        assertThat(problems(draft).violations).containsExactly(TransactionViolation.SPLITS_DO_NOT_ADD_UP)
    }

    @Test
    fun `with no amount stated, the amount is what the lines add up to`() {
        var draft = addLine(splitOf(""))
        assertThat(remainingOfSplit(draft, pln)).isNull()
        assertThat(problems(draft).fields.keys).containsExactly(draft.lines[0].key to DraftField.AMOUNT, draft.lines[1].key to DraftField.AMOUNT)
        draft = draft.line(0) { it.copy(amountText = "10") }.line(1) { it.copy(kind = EntryKind.INCOME, amountText = "2.50") }
        assertThat(linesTotal(draft, pln)).isEqualTo(-750)
        assertThat(ready(draft).amountMinor).isEqualTo(-750)
    }

    @Test
    fun `several empty lines cannot share what remains`() {
        val draft = addLine(splitOf("10"))
        assertThat(remainingOfSplit(draft, pln)).isEqualTo(-1000)
        assertThat(problems(draft).fields.keys).containsExactly(draft.lines[0].key to DraftField.AMOUNT, draft.lines[1].key to DraftField.AMOUNT)
    }

    @Test
    fun `an empty line with nothing remaining is still required`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "10") })
        assertThat(remainingOfSplit(draft, pln)).isEqualTo(0)
        assertThat(problems(draft).fields.keys).containsExactly(draft.lines[1].key to DraftField.AMOUNT)
    }

    @Test
    fun `a bad stated amount is reported on the amount`() {
        assertThat(problems(splitOf("x")).fields.keys).contains(0 to DraftField.AMOUNT)
        assertThat(remainingOfSplit(splitOf("x"), pln)).isNull()
    }

    @Test
    fun `a stored split whose lines differ from its amount is reported, not quietly changed`() {
        val row = row(-300).copy(categoryId = null, splits = listOf(split(0, -100)))
        assertThat(problems(draftOf(row, accounts)).violations).containsExactly(TransactionViolation.SPLITS_DO_NOT_ADD_UP)
    }

    @Test
    fun `removing the last line ends the split and keeps the amount and its sign`() {
        var draft = addLine(splitOf("10", EntryKind.INCOME))
        draft = removeLine(draft, draft.lines[0].key)
        assertThat(draft.isSplit).isTrue()
        draft = removeLine(draft, draft.lines[0].key)
        assertThat(draft.isSplit).isFalse()
        assertThat(ready(draft).amountMinor).isEqualTo(1000)
        // The line left last is the empty one added later, so there is no category to move up.
        assertThat(ready(draft).categoryId).isNull()
        assertThat(ready(draft).memo).isEqualTo("Top")
    }

    @Test
    fun `becoming a split and removing its line gives back the same row`() {
        val plain = new(EntryDraft(0, EntryKind.EXPENSE, "10", categoryId = 1, projectId = 2, memo = "Top"))
        val split = toSplit(plain)
        assertThat(removeLine(split, split.lines[0].key)).isEqualTo(plain)
    }

    @Test
    fun `the last line's category, project and memo move to the top, and its memo replaces the top one`() {
        val split = splitOf("10").line(0) { it.copy(categoryId = 3, projectId = null, memo = "Line") }
        val ended = removeLine(split, split.lines[0].key)
        assertThat(ended.main.categoryId).isEqualTo(3)
        assertThat(ended.main.projectId).isNull()
        assertThat(ended.main.memo).isEqualTo("Line")
        assertThat(ended.main.amountText).isEqualTo("10")
    }

    @Test
    fun `a last line that is a transfer makes the row a transfer to its account`() {
        val split = splitOf("10").line(0) { it.copy(kind = EntryKind.TRANSFER_TO, categoryId = null, targetAccountId = 2, amountText = "10") }
        val ended = removeLine(split, split.lines[0].key)
        assertThat(ended.main.kind).isEqualTo(EntryKind.TRANSFER_TO)
        assertThat(ended.main.targetAccountId).isEqualTo(2)
        assertThat(ready(ended).transfer?.targetAccountId).isEqualTo(AccountId(2))
        assertThat(ready(ended).amountMinor).isEqualTo(-1000)
    }

    @Test
    fun `a split can start again after ending`() {
        val ended = splitOf("10").let { removeLine(it, it.lines[0].key) }
        val again = toSplit(ended)
        assertThat(again.main.amountText).isEqualTo("10")
        assertThat(again.lines.single().amountText).isEmpty()
    }

    @Test
    fun `entry keys stay distinct after removing and adding lines`() {
        var draft = addLine(toSplit(new(EntryDraft(0))))
        draft = removeLine(draft, draft.lines[0].key)
        draft = addLine(addLine(draft))
        assertThat((draft.lines.map { it.key } + draft.main.key).toSet()).hasSize(4)
    }

    @Test
    fun `voiding takes the receiving sides along, and other status changes leave them alone`() {
        val draft = draftOf(row(-500).copy(categoryId = null, status = CLEARED, transfer = TransferLeg(AccountId(2), 500, RECONCILED)), accounts)
        assertThat(withStatus(draft, RECONCILED).main.targetStatus).isEqualTo(RECONCILED)
        assertThat(withStatus(draft, UNRECONCILED).main.targetStatus).isEqualTo(RECONCILED)
        val voided = withStatus(draft, VOID)
        assertThat(voided.main.targetStatus).isEqualTo(VOID)
        assertThat(withStatus(voided, CLEARED).main.targetStatus).isEqualTo(CLEARED)
    }

    @Test
    fun `a copy is a new unchecked row dated today`() {
        val leg = TransferLeg(AccountId(2), 500, RECONCILED)
        val original = draftOf(row(-500).copy(categoryId = null, status = RECONCILED, transfer = leg), accounts)
        val copied = ready(copyOf(original, day.plusDays(3)))
        assertThat(copied.id).isEqualTo(TransactionId.NEW)
        assertThat(copied.date).isEqualTo(day.plusDays(3))
        assertThat(copied.status).isEqualTo(UNRECONCILED)
        assertThat(copied.transfer).isEqualTo(leg.copy(status = UNRECONCILED))
    }

    @Test
    fun `a copied line comes right after its original, and only the lines change`() {
        val leg = TransferLeg(AccountId(2), 50, RECONCILED)
        val original = row(-250).copy(categoryId = null, splits = listOf(split(0, -100), split(0, -50, leg), split(0, -100)))
        val draft = draftOf(original, accounts)

        val copied = copyLine(draft, draft.lines[0].key)
        assertThat(copied.lines.map { it.amountText }).containsExactly("1.00", "1.00", "0.50", "1.00").inOrder()
        assertThat(copied.lines[1].copy(key = copied.lines[0].key)).isEqualTo(copied.lines[0])
        assertThat(copied.lines.map { it.key }.toSet()).hasSize(4)
        assertThat(copied.main).isEqualTo(draft.main)
        // The copy puts the lines 1.00 past the amount, so it cannot be saved until that is put right.
        assertThat(problems(copied).violations).containsExactly(TransactionViolation.SPLITS_DO_NOT_ADD_UP)
        assertThat(ready(copied.copy(main = copied.main.copy(amountText = "3.50"))).splits).hasSize(4)

        val transfer = copyLine(draft, draft.lines[1].key)
        assertThat(transfer.lines[2].targetAccountId).isEqualTo(2)
        assertThat(transfer.lines[1].targetStatus).isEqualTo(RECONCILED)
        assertThat(transfer.lines[2].targetStatus).isEqualTo(draft.status)

        assertThat(copyLine(draft, 99)).isEqualTo(draft)
    }

    @Test
    fun `a copy of a split keeps every line, and its transfers start unchecked`() {
        val original = row(-150).copy(
            categoryId = null,
            status = RECONCILED,
            splits = listOf(split(0, -100), split(0, -50, TransferLeg(AccountId(2), 50, RECONCILED))),
        )
        val copied = ready(copyOf(draftOf(original, accounts), day.plusDays(3)))
        assertThat(copied.id).isEqualTo(TransactionId.NEW)
        assertThat(copied.date).isEqualTo(day.plusDays(3))
        assertThat(copied.status).isEqualTo(UNRECONCILED)
        assertThat(copied.amountMinor).isEqualTo(-150)
        assertThat(copied.splits.map { it.amountMinor }).containsExactly(-100L, -50L).inOrder()
        assertThat(copied.splits[0].categoryId).isEqualTo(CategoryId(1))
        assertThat(copied.splits[0].memo).isEqualTo("Line 0")
        assertThat(copied.splits[1].transfer).isEqualTo(TransferLeg(AccountId(2), 50, UNRECONCILED))
    }

    @Test
    fun `a new transfer's other side starts with the transaction's status`() {
        val entry = withKind(EntryDraft(0), EntryKind.TRANSFER_TO, CLEARED)
        assertThat(entry.targetStatus).isEqualTo(CLEARED)
        assertThat(withKind(entry.copy(targetStatus = VOID), EntryKind.TRANSFER_FROM, CLEARED).targetStatus).isEqualTo(VOID)
    }

    @Test
    fun `filling the remaining amount goes into the first line without an amount`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "2.50") })
        val filled = fillRemaining(draft, pln, draft.lines[1].key)!!
        assertThat(filled.lines[1].amountText).isEqualTo(typed("7.50"))
        assertThat(filled.lines[1].kind).isEqualTo(EntryKind.EXPENSE)
        assertThat(remainingOfSplit(filled, pln)).isEqualTo(0)
    }

    @Test
    fun `with no line open, the whole amount becomes what the lines add up to`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "12") }).line(1) { it.copy(amountText = "3") }
        val filled = fillRemaining(draft, pln, target = null)!!
        assertThat(filled.main.amountText).isEqualTo(typed("15.00"))
        assertThat(filled.main.kind).isEqualTo(EntryKind.EXPENSE)
        assertThat(filled.lines.map { it.amountText }).containsExactly("12", "3").inOrder()
        assertThat(remainingOfSplit(filled, pln)).isEqualTo(0)
    }

    @Test
    fun `a line pushed past zero turns from expense to income`() {
        val draft = addLine(splitOf("10").line(0) { it.copy(amountText = "15") })
        val filled = fillRemaining(draft, pln, draft.lines[1].key)!!
        assertThat(filled.lines[1].kind).isEqualTo(EntryKind.INCOME)
        assertThat(filled.lines[1].amountText).isEqualTo(typed("5.00"))
        assertThat(remainingOfSplit(filled, pln)).isEqualTo(0)
    }

    @Test
    fun `nothing to fill when the lines already add up`() {
        assertThat(fillRemaining(splitOf("10").line(0) { it.copy(amountText = "10") }, pln, null)).isNull()
    }

    private fun typed(text: String) = app.helsing85.finance.core.domain.typedDecimal(java.math.BigDecimal(text))

    @Test
    fun `a rate fills in the other amount, rounded to its currency`() {
        val eur = accounts.getValue(3).currency()
        val jpy = accounts.getValue(4).currency()
        assertThat(otherAmountAt("100", "0.2345", pln, eur)).isEqualTo(typed("23.45"))
        assertThat(otherAmountAt("10.01", "0.5", pln, eur)).isEqualTo(typed("5.01"))
        assertThat(otherAmountAt("10", "35.555", pln, jpy)).isEqualTo(typed("356"))
        assertThat(otherAmountAt("x", "1", pln, eur)).isNull()
        assertThat(otherAmountAt("10", "", pln, eur)).isNull()
    }

    @Test
    fun `the rate of two amounts reads back`() {
        val eur = accounts.getValue(3).currency()
        assertThat(rateBetween("100", "23.45", pln, eur)).isEqualTo(java.math.BigDecimal("0.2345"))
        assertThat(rateBetween("0", "1", pln, eur)).isNull()
    }

    @Test
    fun `filling the remaining amount goes into the line being edited`() {
        // 10 split as 2 and 3, with a third line still empty: 5 remains, and the first line is being edited.
        val draft = addLine(addLine(splitOf("10").line(0) { it.copy(amountText = "2") }).line(1) { it.copy(amountText = "3") })
        val filled = fillRemaining(draft, pln, target = draft.lines[0].key)!!
        assertThat(signedLine(filled.lines[0], pln)).isEqualTo(-700)
        assertThat(filled.lines[2].amountText).isEmpty()
        assertThat(remainingOfSplit(filled, pln)).isEqualTo(0)
    }
}
