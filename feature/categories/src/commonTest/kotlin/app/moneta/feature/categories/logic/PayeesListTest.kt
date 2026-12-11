package app.moneta.feature.categories.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val wallet = AccountId(Uuid.fromLongs(3, 9))
private val shopId = PayeeId(Uuid.fromLongs(5, 1))
private val taxiId = PayeeId(Uuid.fromLongs(5, 2))
private val friendId = PayeeId(Uuid.fromLongs(5, 3))
private val unusedId = PayeeId(Uuid.fromLongs(5, 4))
private val shop = Payee(shopId, "Ереван Сити", null, meta)
private val taxi = Payee(taxiId, "GG такси", null, meta)
private val friend = Payee(friendId, "Арам", null, meta)
private val unused = Payee(unusedId, "Тест-кафе", null, meta)

private var nextOperation = 100L

private fun operation(details: OperationDetails) = Operation(
    OperationId(Uuid.fromLongs(6, nextOperation++)), LocalDate(2026, 11, 1), details, null, emptySet(), null, null, null, meta,
)

private fun expense(payee: PayeeId, category: CategoryId?) =
    operation(OperationDetails.Expense(wallet, 10, category, payee))

class PayeesListTest {

    @Test
    fun `WHEN payees have operations EXPECT most used first with count and frequent category`() {
        // Prepare
        val operations = listOf(
            expense(shopId, foodId), expense(shopId, foodId), expense(shopId, cafeId),
            expense(taxiId, transportId),
        )
        val expected = listOf(
            "Ереван Сити" to "3 операции · Food",
            "GG такси" to "1 операция · Transport",
            "Арам" to PayeesList.NO_OPERATIONS,
            "Тест-кафе" to PayeesList.NO_OPERATIONS,
        )

        // Do
        val actual = PayeesList.build(listOf(unused, friend, taxi, shop), operations, emptyList(), listOf(food, cafe, transport))
            .map { it.name to it.subtitle }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is a debt counterparty EXPECT debts counted without category`() {
        // Prepare
        val operations = listOf(operation(OperationDetails.Debt(wallet, 500, DebtDirection.GIVEN, friendId)))
        val expected = 1 to "1 операция"

        // Do
        val row = PayeesList.build(listOf(friend), operations, emptyList(), emptyList()).single()
        val actual = row.operationCount to row.subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query typed EXPECT only payees whose name contains it in any case`() {
        // Prepare
        val expected = listOf("GG такси")

        // Do
        val rows = PayeesList.build(listOf(shop, taxi, friend), emptyList(), emptyList(), emptyList())
        val actual = PayeesList.filter(rows, " ТАКСИ ").map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is named only by a recurring rule EXPECT the rule shown and no deletion`() {
        // Prepare
        val rule = RecurringOperation(
            id = RecurringOperationId(Uuid.fromLongs(7, 1)),
            details = OperationDetails.Expense(wallet, 5_000, null, unusedId),
            comment = null,
            rule = RecurrenceRule(LocalDate(2026, 11, 5), null, PeriodUnit.MONTH, 1, monthDay = 5),
            externalRef = null,
            meta = meta,
        )
        val expected = Triple("1 регулярный платёж", 1, false)

        // Do
        val row = PayeesList.build(listOf(unused), emptyList(), listOf(rule), emptyList()).single()
        val actual = Triple(row.subtitle, row.ruleCount, row.deletable)

        // Check
        assertEquals(expected, actual)
    }
}
