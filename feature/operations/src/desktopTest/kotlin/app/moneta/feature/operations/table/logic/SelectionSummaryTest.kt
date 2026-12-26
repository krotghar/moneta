package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 12, 26)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.fromLongs(9, 9)))

private fun account(number: Long, currency: CurrencyCode) = Account(
    AccountId(Uuid.fromLongs(1, number)), "Account $number", AccountType.CARD, currency, true, false, Money(0, currency),
    LocalDate(2026, 1, 1), null, null, meta,
)

private val card = account(1, AMD)
private val dollars = account(2, USD)
private val food = Category(CategoryId(Uuid.fromLongs(2, 1)), null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta)

private fun operation(number: Long, details: OperationDetails) =
    Operation(OperationId(Uuid.fromLongs(4, number)), today, details, null, emptySet(), null, null, null, meta)

private val refs = TableRefs(listOf(card, dollars), listOf(food), emptyList(), emptyList(), AMD, null, emptyMap(), today)

private val operations = listOf(
    operation(1, OperationDetails.Expense(card.id, 30_000, food.id, null)),
    operation(2, OperationDetails.Expense(card.id, 20_000, food.id, null)),
    operation(3, OperationDetails.Debt(card.id, 10_000, DebtDirection.RECEIVED, PayeeId(Uuid.fromLongs(3, 1)))),
    operation(4, OperationDetails.Transfer(card.id, 70_000, dollars.id, 200, null)),
    operation(5, OperationDetails.Expense(dollars.id, 500, null, null)),
)

private val rent = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(5, 1)), OperationDetails.Expense(card.id, 900_000, null, null), null,
    RecurrenceRule(today, null, PeriodUnit.MONTH, 1), null, meta,
)

class SelectionSummaryTest {

    @Test
    fun `WHEN rows of every kind and two currencies are marked EXPECT each sum apart and the waiting ones only counted`() {
        // Prepare
        val rows = TableRowMapper.map(operations, refs, emptySet()).rows + TableRowMapper.planned(listOf(PlannedOccurrence(rent, today)), refs)
        val expected = listOf<Any?>(
            6,
            1,
            listOf(
                SelectionSummary.Flow(SelectionSummary.Kind.Expense, Money(50_000, AMD)),
                SelectionSummary.Flow(SelectionSummary.Kind.Expense, Money(500, USD)),
                SelectionSummary.Flow(SelectionSummary.Kind.Income, Money(10_000, AMD)),
                SelectionSummary.Flow(SelectionSummary.Kind.Transfer, Money(70_000, AMD)),
            ),
            listOf("Переводы" to 1, "Food" to 2, "Долг" to 1, "Без категории" to 1),
        )

        // Do
        val summary = SelectionSummary.of(rows, refs)
        val actual = listOf<Any?>(summary.count, summary.planned, summary.flows, summary.lines.map { it.name to it.count })

        // Check
        assertEquals(expected, actual)
    }
}
