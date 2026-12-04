package app.moneta.core.model.operation

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val from = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val to = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a2"))
private val category = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1"))
private val payee = PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b1"))
private val counterparty = PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b2"))

private val expense = OperationDetails.Expense(from, 100, category, payee)
private val income = OperationDetails.Income(from, 100, category, payee)
private val transfer = OperationDetails.Transfer(from, 100, to, 100, category)
private val givenDebt = OperationDetails.Debt(from, 100, DebtDirection.GIVEN, counterparty, category)
private val receivedDebt = OperationDetails.Debt(from, 100, DebtDirection.RECEIVED, counterparty)

class OperationDetailsPartsTest {

    @Test
    fun `WHEN categoryId of expense EXPECT its category`() {
        // Prepare / Do
        val actual = expense.categoryId()
        // Check
        assertEquals(category, actual)
    }

    @Test
    fun `WHEN categoryId of income EXPECT its category`() {
        // Prepare / Do
        val actual = income.categoryId()
        // Check
        assertEquals(category, actual)
    }

    @Test
    fun `WHEN categoryId of transfer EXPECT its category`() {
        // Prepare / Do
        val actual = transfer.categoryId()
        // Check
        assertEquals(category, actual)
    }

    @Test
    fun `WHEN categoryId of given debt EXPECT its category`() {
        // Prepare / Do
        val actual = givenDebt.categoryId()
        // Check
        assertEquals(category, actual)
    }

    @Test
    fun `WHEN categoryId of received debt EXPECT null`() {
        // Prepare / Do
        val actual = receivedDebt.categoryId()
        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN accountIds of transfer EXPECT from then to`() {
        // Prepare
        val expected = listOf(from, to)
        // Do
        val actual = transfer.accountIds()
        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accountIds of expense income and debt EXPECT their single account`() {
        // Prepare
        val expected = listOf(listOf(from), listOf(from), listOf(from), listOf(from))
        // Do
        val actual = listOf(expense, income, givenDebt, receivedDebt).map { it.accountIds() }
        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN primaryAccountId of transfer EXPECT source account`() {
        // Prepare / Do
        val actual = transfer.primaryAccountId()
        // Check
        assertEquals(from, actual)
    }

    @Test
    fun `WHEN primaryAccountId of expense income and debt EXPECT their account`() {
        // Prepare
        val expected = listOf(from, from, from, from)
        // Do
        val actual = listOf(expense, income, givenDebt, receivedDebt).map { it.primaryAccountId() }
        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payeeId of expense and income EXPECT payee`() {
        // Prepare
        val expected = listOf(payee, payee)
        // Do
        val actual = listOf(expense, income).map { it.payeeId() }
        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payeeId of debt EXPECT counterparty`() {
        // Prepare
        val expected = listOf(counterparty, counterparty)
        // Do
        val actual = listOf(givenDebt, receivedDebt).map { it.payeeId() }
        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payeeId of transfer EXPECT null`() {
        // Prepare / Do
        val actual = transfer.payeeId()
        // Check
        assertEquals(null, actual)
    }
}
