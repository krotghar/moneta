package app.moneta.feature.imports.ui.model

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import app.moneta.imports.zenmoney.model.RecurringCandidate
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val amd = CurrencyCode("AMD")
private val monday = LocalDate(2026, 3, 2)
private val the25th = LocalDate(2026, 3, 25)

private val salary = RecurringCandidate(
    zenId = "salary",
    kind = OperationKind.INCOME,
    amount = Money(85_000_000, amd),
    accountName = "Card",
    categoryName = "Salary",
    payeeName = null,
    unit = PeriodUnit.MONTH,
    step = 1,
    startDate = the25th,
    alreadyImported = false,
)

class RulesModelTest {

    @Test
    fun `WHEN rule has category EXPECT category as title`() {
        // Prepare
        val candidate = salary.copy(payeeName = "Employer")
        val expected = "Salary"

        // Do
        val actual = ruleRow(candidate, checked = false).title

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has category and payee EXPECT payee in subtitle`() {
        // Prepare
        val candidate = salary.copy(payeeName = "Employer")
        val expected = "каждое 25-е · Card · Employer"

        // Do
        val actual = ruleRow(candidate, checked = false).subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has no category EXPECT payee as title and none in subtitle`() {
        // Prepare
        val candidate = salary.copy(categoryName = null, payeeName = "Employer")
        val expected = Pair("Employer", "каждое 25-е · Card")

        // Do
        val row = ruleRow(candidate, checked = false)
        val actual = Pair(row.title, row.subtitle)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has neither category nor payee EXPECT kind as title`() {
        // Prepare
        val kinds = OperationKind.entries
        val expected = listOf("Расход", "Доход", "Перевод", "Долг")

        // Do
        val actual = kinds.map { ruleRow(salary.copy(kind = it, categoryName = null), false).title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule kinds mapped EXPECT amount kinds without sign for transfers and debts`() {
        // Prepare
        val expected = listOf(AmountKind.Expense, AmountKind.Income, AmountKind.Transfer, AmountKind.Transfer)

        // Do
        val actual = OperationKind.entries.map { ruleRow(salary.copy(kind = it), false).amountKind }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule already imported EXPECT note`() {
        // Prepare
        val expected = "уже перенесено"

        // Do
        val actual = ruleRow(salary.copy(alreadyImported = true), checked = true).note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schedule has step 1 EXPECT every phrase for each unit`() {
        // Prepare
        val expected = listOf("каждый день", "каждый понедельник", "каждое 25-е", "каждый год, 25 марта")
        val starts = listOf(monday, monday, the25th, the25th)

        // Do
        val actual = PeriodUnit.entries.mapIndexed { index, unit -> schedule(unit, 1, starts[index]) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly schedule has several weekdays EXPECT phrase with the weekdays`() {
        // Prepare
        val expected = "каждую неделю, пн и чт"

        // Do
        val actual = schedule(PeriodUnit.WEEK, 1, monday, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schedule has step 3 EXPECT every N phrase for each unit`() {
        // Prepare
        val expected = listOf("раз в 3 дн.", "раз в 3 нед., по понедельникам", "раз в 3 мес., 25-го", "раз в 3 г., 25 марта")
        val starts = listOf(monday, monday, the25th, the25th)

        // Do
        val actual = PeriodUnit.entries.mapIndexed { index, unit -> schedule(unit, 3, starts[index]) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly schedule starts on each weekday EXPECT agreed phrase`() {
        // Prepare
        val expected = listOf(
            "каждый понедельник", "каждый вторник", "каждую среду", "каждый четверг",
            "каждую пятницу", "каждую субботу", "каждое воскресенье",
        )

        // Do
        val actual = (0..6).map { schedule(PeriodUnit.WEEK, 1, LocalDate(2026, 3, 2 + it)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules header requested EXPECT plural form`() {
        // Prepare
        val expected = listOf("Найдено 1 правило", "Найдено 3 правила", "Найдено 7 правил")

        // Do
        val actual = listOf(1, 3, 7).map(::rulesHeader)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN confirm label requested EXPECT count or continue without rules`() {
        // Prepare
        val expected = listOf("Продолжить без правил", "Перенести 4")

        // Do
        val actual = listOf(0, 4).map(::confirmLabel)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all rules selected EXPECT clear label otherwise select label`() {
        // Prepare
        val expected = listOf("Выбрать все", "Выбрать все", "Снять все")

        // Do
        val actual = listOf(selectAllLabel(0, 3), selectAllLabel(2, 3), selectAllLabel(3, 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected label requested EXPECT selected of total`() {
        // Prepare
        val expected = "Выбрано 2 из 7"

        // Do
        val actual = selectedLabel(2, 7)

        // Check
        assertEquals(expected, actual)
    }
}
