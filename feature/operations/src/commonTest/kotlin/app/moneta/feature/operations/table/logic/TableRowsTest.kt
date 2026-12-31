package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.feed.AMD
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.USD
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.oldAccountId
import app.moneta.feature.operations.feed.recurringId
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.usdCardId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class TableRowsTest {

    private fun row(operation: Operation, refs: TableRefs = refsWith()): TableRow = TableRowMapper.map(listOf(operation), refs, emptySet()).rows.single()

    @Test
    fun `WHEN operation has a payee a person two accounts only a category or nothing EXPECT the title by the first of them`() {
        // Prepare
        val noPayee = expense.copy(details = OperationDetails.Expense(cardId, 100, cafeId, null))
        val bare = expense.copy(details = OperationDetails.Expense(cardId, 100, null, null))
        val expected = listOf("Пиццерия", "Долг: Аня", "Карта Ameria → Вклад", "Кафе", "Без получателя")

        // Do
        val actual = listOf(expense, givenDebt, transferOut, noPayee, bare).map { row(it).title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN title comes from anything but the payee EXPECT the payee field empty`() {
        // Prepare
        val noPayee = expense.copy(details = OperationDetails.Expense(cardId, 100, cafeId, null))
        val expected = listOf("Пиццерия", "", "", "")

        // Do
        val actual = listOf(expense, noPayee, transferOut, givenDebt).map { row(it).payee }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has no category EXPECT the text of its kind`() {
        // Prepare
        val outWithout = transferOut.copy(details = OperationDetails.Transfer(cardId, 700_000, depositId, 700_000, null))
        val expected = listOf("Кафе", "Без категории", "Из свободных", "Перевод", "Долг")

        // Do
        val actual = listOf(expense, income, outWithout, transferInside, receivedDebt).map { row(it).category }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN purchase or transfer has a second amount EXPECT the account one shown and the other kept aside`() {
        // Prepare
        val expected = listOf(
            Money(780_000, AMD) to Money(2_000, USD),
            Money(780_000, AMD) to Money(2_000, USD),
            Money(700_000, AMD) to null,
        )

        // Do
        val actual = listOf(foreignPurchase, exchange, transferOut).map { row(it).let { row -> row.amount to row.secondary } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is in dollars EXPECT its amount in the main currency too none without a rate`() {
        // Prepare
        val dollars = expense.copy(details = OperationDetails.Expense(usdCardId, 1_000, null, null))
        val expected = listOf<Long?>(500_000, 390_000, null)

        // Do
        val actual = listOf(row(expense).mainMinor, row(dollars).mainMinor, row(dollars, refsWith(noRate)).mainMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN texts are asked EXPECT date sign by the kind tags by name and the author`() {
        // Prepare
        val expected = listOf(
            "28 ноя", formatAmount(Money(500_000, AMD), AmountSign.Minus), formatAmount(Money(500_000, AMD), AmountSign.Plus),
            formatAmount(Money(700_000, AMD), AmountSign.None), "Поездка, для дома", "Вера", FeedDetail.Operation(expense.id).encode(),
        )

        // Do
        val row = row(expense)
        val actual = listOf(
            row.dateText, row.amountText, row(income).amountText, row(transferInside).amountText,
            row.tags.joinToString { it.name }, row.author, row.key,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one operation changed EXPECT the other rows kept as the same instances`() {
        // Prepare
        val refs = refsWith()
        val second = income.copy(id = operationId(2))
        val before = TableRowMapper.map(listOf(expense, second), refs, emptySet())
        val expected = listOf(false, true)

        // Do
        val after = TableRowMapper.map(listOf(expense.copy(comment = "ужин"), second.copy()), refs, emptySet(), before)
        val actual = after.rows.zip(before.rows) { new, old -> new === old }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation was sorted out or the names changed EXPECT its row made anew`() {
        // Prepare
        val refs = refsWith()
        val before = TableRowMapper.map(listOf(expense), refs, setOf(expense.id))
        val expected = listOf(true, false, false)

        // Do
        val actual = listOf(
            TableRowMapper.map(listOf(expense), refs, setOf(expense.id), before),
            TableRowMapper.map(listOf(expense), refs, emptySet(), before),
            TableRowMapper.map(listOf(expense), refsWith(), setOf(expense.id), before),
        ).map { it.rows.single() === before.rows.single() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations were posted from rules EXPECT only the repeating one marked`() {
        // Prepare
        val posted = expense.copy(recurringOperationId = recurringId)
        val expected = listOf(OperationMark.Recurring, null)

        // Do
        val actual = listOf(refsWith(), refsWith(oneTimeRules = setOf(recurringId))).map { row(posted, it).mark }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrences are mapped EXPECT planned rows the past one overdue one of an unknown account left out`() {
        // Prepare
        val occurrences = listOf(
            PlannedOccurrence(monthlyRule, LocalDate(2026, 11, 28)),
            PlannedOccurrence(monthlyRule, today),
            PlannedOccurrence(monthlyRule.copy(details = OperationDetails.Expense(oldAccountId, 100, null, null)), today),
        )
        val expected = listOf(
            listOf(FeedDetail.Planned(occurrences[0].key).encode(), "Пиццерия", "аренда", AmountKind.Expense, true, true),
            listOf(FeedDetail.Planned(occurrences[1].key).encode(), "Пиццерия", "аренда", AmountKind.Expense, true, false),
        )

        // Do
        val actual = TableRowMapper.planned(occurrences, refsWith()).map { listOf(it.key, it.title, it.comment, it.amountKind, it.planned, it.overdue) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT it planned but still an operation`() {
        // Prepare
        val expected = true to futureExpense

        // Do
        val actual = row(futureExpense).let { it.planned to it.operation }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row is an occurrence EXPECT no field edited in place`() {
        // Prepare
        val row = assertNotNull(TableRowMapper.planned(listOf(PlannedOccurrence(monthlyRule, today)), refsWith()).singleOrNull())
        val expected = EditField.entries.map { EditAccess.None(null) }

        // Do
        val actual = EditField.entries.map { row.access(it, accountsById, today) }

        // Check
        assertEquals<List<EditAccess>>(expected, actual)
    }

    @Test
    fun `WHEN operations are of this year and of others EXPECT the short date and the one in figures`() {
        // Prepare
        val expected = listOf("28 янв", "28.01.27", "9 дек", "09.12.25")
        val dates = listOf(LocalDate(2026, 1, 28), LocalDate(2027, 1, 28), LocalDate(2026, 12, 9), LocalDate(2025, 12, 9))

        // Do
        val actual = TableRowMapper.map(dates.map { expense.copy(date = it) }, refsWith(), emptySet()).rows.map { it.dateText }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day of the week is asked EXPECT it only for this year`() {
        // Prepare
        val expected = listOf("9 дек ср", "09.12.25")
        val dates = listOf(LocalDate(2026, 12, 9), LocalDate(2025, 12, 9))

        // Do
        val actual = TableRowMapper.map(dates.map { expense.copy(date = it) }, refsWith(), emptySet()).rows.map { it.dateText(weekday = true) }

        // Check
        assertEquals(expected, actual)
    }
}
