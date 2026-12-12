package app.helsing85.finance.feature.schedules

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class DueGroupTest {
    private val today = LocalDate.of(2026, 11, 10)

    @Test
    fun `groups dates as the old app's list did`() {
        fun group(date: String?) = dueGroup(date?.let(LocalDate::parse), today)
        assertThat(group("2026-11-09")).isEqualTo(DueGroup.Overdue)
        assertThat(group("2025-01-01")).isEqualTo(DueGroup.Overdue)
        assertThat(group("2026-11-10")).isEqualTo(DueGroup.Today)
        assertThat(group("2026-11-30")).isEqualTo(DueGroup.ThisMonth)
        assertThat(group("2026-12-01")).isEqualTo(DueGroup.NextMonth)
        assertThat(group("2027-01-31")).isEqualTo(DueGroup.NextYear)
        assertThat(group("2027-12-31")).isEqualTo(DueGroup.NextYear)
        assertThat(group("2028-03-01")).isEqualTo(DueGroup.InYears(2))
        assertThat(group(null)).isEqualTo(DueGroup.NothingLeft)
        assertThat(dueGroup(LocalDate.parse("2026-05-20"), LocalDate.parse("2026-02-10"))).isEqualTo(DueGroup.InMonths(3))
    }

    @Test
    fun `the sample list puts each schedule under its group, soonest first`() {
        val groups = SampleSchedules.state.groups
        assertThat(groups.map { it.due }).containsExactly(
            DueGroup.Overdue, DueGroup.Today, DueGroup.ThisMonth, DueGroup.NextYear,
        ).inOrder()
        assertThat(groups.first { it.due == DueGroup.ThisMonth }.rows.map { it.id }).containsExactly(5L, 3L, 4L).inOrder()
        assertThat(groups.first().rows.single().reminderDue).isTrue()
        assertThat(groups.first { it.due == DueGroup.ThisMonth }.rows.first { it.id == 3L }.reminderDue).isTrue()
        assertThat(groups.first { it.due == DueGroup.ThisMonth }.rows.first { it.id == 4L }.reminderDue).isFalse()
    }

    @Test
    fun `a split of one line shows its category, and of two lines shows as a split`() {
        val insurance = SampleSchedules.schedules.first { it.id.value == 6L }
        val oneLine = insurance.copy(template = insurance.template.copy(payee = null, splits = insurance.template.splits.take(1)))
        val twoLines = insurance.copy(id = app.helsing85.finance.core.model.ScheduleId(8), template = insurance.template.copy(payee = null))
        val rows = scheduleGroups(listOf(oneLine, twoLines), SampleSchedules.choices, today, java.time.DayOfWeek.MONDAY).flatMap { it.rows }
        val one = rows.first { it.id == 6L }
        assertThat(one.kind).isEqualTo(RowKind.Category("Home"))
        assertThat(one.swatch).isEqualTo(RowSwatch.Argb(0xFF3F51B5.toInt()))
        assertThat(one.payee).isNull()
        val two = rows.first { it.id == 8L }
        assertThat(two.kind).isEqualTo(RowKind.Split(2))
        assertThat(two.swatch).isEqualTo(RowSwatch.Nothing)
    }
}
