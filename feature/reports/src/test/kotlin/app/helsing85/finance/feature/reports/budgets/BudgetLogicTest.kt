package app.helsing85.finance.feature.reports.budgets

import app.helsing85.finance.core.data.ReportLabel
import app.helsing85.finance.core.domain.budget.BudgetView
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.feature.reports.NONE_KEY
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Test

class BudgetLogicTest {
    private val pln = Currency(CurrencyCode("PLN"), 2)
    private val jpy = Currency(CurrencyCode("JPY"), 0)
    private val start = LocalDate.of(2026, 1, 1)

    private fun draft() = BudgetDraft(name = "Food", amountText = "1 200,50", currency = pln, start = start)

    @Test
    fun `an expense budget is saved negative, an income one positive`() {
        assertThat(draft().toBudget()!!.plannedMinor).isEqualTo(-120_050L)
        assertThat(draft().copy(expense = false).toBudget()!!.plannedMinor).isEqualTo(120_050L)
    }

    @Test
    fun `problems stop saving`() {
        assertThat(draft().copy(name = " ").problems).containsExactly(DraftProblem.NAME_BLANK)
        assertThat(draft().copy(amountText = "").problems).containsExactly(DraftProblem.AMOUNT_EMPTY)
        assertThat(draft().copy(amountText = "0").problems).containsExactly(DraftProblem.AMOUNT_ZERO)
        assertThat(draft().copy(amountText = "1.5", currency = jpy).problems).containsExactly(DraftProblem.AMOUNT_INVALID)
        assertThat(draft().copy(stepText = "0").problems).containsExactly(DraftProblem.STEP_INVALID)
        assertThat(draft().copy(endKind = EndKind.AFTER, countText = "x").problems).containsExactly(DraftProblem.COUNT_INVALID)
        assertThat(draft().copy(countText = "x").problems).isEmpty()
        assertThat(draft().copy(name = "").toBudget()).isNull()
    }

    @Test
    fun `repeat and ending come from the fields`() {
        val budget = draft().copy(unit = RepeatUnit.WEEKS, stepText = "2", endKind = EndKind.AFTER, countText = "6").toBudget()!!
        assertThat(budget.repeat).isEqualTo(Repeat.Weeks(2))
        assertThat(budget.ending).isEqualTo(Ending.After(6))
        assertThat(draft().copy(endKind = EndKind.ON, endDate = LocalDate.of(2026, 6, 1)).toBudget()!!.ending).isEqualTo(Ending.On(LocalDate.of(2026, 6, 1)))
        assertThat(draft().toBudget()!!.filter.transfers).isEqualTo(TransferMode.NEVER)
    }

    @Test
    fun `a stored repeat the editor cannot show survives until changed`() {
        val stored = draft().toBudget()!!.copy(id = BudgetId(4), repeat = Repeat.Weeks(1, setOf(DayOfWeek.MONDAY)), description = "Note")
        val opened = BudgetDraft.of(stored, pln)
        assertThat(opened.unit).isEqualTo(RepeatUnit.WEEKS)
        assertThat(opened.toBudget()).isEqualTo(stored)
        assertThat(opened.copy(stepText = "3").toBudget()!!.repeat).isEqualTo(Repeat.Weeks(3))

        val once = stored.copy(repeat = Repeat.Once, ending = Ending.On(LocalDate.of(2026, 3, 31)))
        assertThat(BudgetDraft.of(once, pln).toBudget()).isEqualTo(once)
        assertThat(BudgetDraft.of(once, pln).copy(unit = RepeatUnit.DAYS).toBudget()!!.repeat).isEqualTo(Repeat.Days(1))
    }

    @Test
    fun `an opened budget shows its amount without the sign`() {
        val opened = BudgetDraft.of(draft().toBudget()!!, pln)
        assertThat(opened.amountText).isEqualTo("1200.50")
        assertThat(opened.expense).isTrue()
    }

    @Test
    fun `standing reads expense and income budgets alike`() {
        assertThat(standing(-30_000, -50_000)).isEqualTo(Standing(30_000, 50_000, 0.6f, 20_000, over = false, reached = false))
        assertThat(standing(-60_000, -50_000).over).isTrue()
        assertThat(standing(-60_000, -50_000).progress).isEqualTo(1f)
        assertThat(standing(5_000, -50_000).progress).isEqualTo(0f)
        assertThat(standing(50_000, 50_000)).isEqualTo(Standing(50_000, 50_000, 1f, 0, over = false, reached = true))
        assertThat(standing(20_000, 50_000).reached).isFalse()
    }

    @Test
    fun `choices keep how they were chosen, and new parents take their children`() {
        val labels = mapOf(10L to ReportLabel(10, null, "Food", null), 11L to ReportLabel(11, 10, "Fruit", null))
        assertThat(choicesOf(setOf("10", "11", NONE_KEY), emptyMap(), labels)).containsExactly(IdChoice(10, true), IdChoice(11, false)).inOrder()
        assertThat(choicesOf(setOf("10"), mapOf(10L to false), labels)).containsExactly(IdChoice(10, false))
        assertThat(choicesOf(setOf("-1"), mapOf(-1L to false), labels)).containsExactly(IdChoice(-1, false))
        assertThat(treeKeys(listOf(10), true)).containsExactly("10", NONE_KEY)
        assertThat(treeNames(listOf(11, 10), true, labels, "None")).containsExactly("None", "Food", "Food: Fruit").inOrder()
        val many = { n: Int -> "$n chosen" }
        assertThat(chosenText(treeNames(emptyList(), false, labels, "None"), "All", many)).isEqualTo("All")
        assertThat(chosenText(treeNames(listOf(11), false, labels, "None"), "All", many)).isEqualTo("Food: Fruit")
        assertThat(chosenText(treeNames(listOf(11, 10), true, labels, "None"), "All", many)).isEqualTo("3 chosen")
    }

    @Test
    fun `the list shows the view's periods with what counted`() {
        val state = SampleBudgets.state(BudgetView.THIS_MONTH)
        val food = state.cards.single { it.name == "Food" }
        assertThat(food.periods.single().range).isEqualTo(DateRange(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)))
        // Groceries and restaurants in March, and the café in euros at 4.2861.
        assertThat(food.periods.single().actualMinor).isEqualTo(-(87_430L + 12_600 + 19_287))
        assertThat(food.periods.single().holdsToday).isTrue()
        assertThat(SampleBudgets.state(BudgetView.LAST_YEAR).cards).isEmpty()
        assertThat(SampleBudgets.state(BudgetView.LAST_YEAR).budgetCount).isEqualTo(3)
    }

    @Test
    fun `a period's reports count what the budget counts`() {
        val card = SampleBudgets.state(BudgetView.CURRENT).cards.single { it.name == "Food" }
        val spec = card.report(card.periods.single().range, app.helsing85.finance.core.domain.report.ReportType.BY_SUBCATEGORY)
        assertThat(spec.period).isEqualTo("C2026-03-01:2026-03-31")
        assertThat(spec.transfers).isEqualTo(TransferMode.NEVER)
        assertThat(spec.categories.map { it.id to it.withChildren }).containsExactly(10L to true)
        assertThat(spec.currency).isEqualTo("PLN")
        assertThat(Choice(CategoryId(10), true).withChildren).isTrue()
    }
}
