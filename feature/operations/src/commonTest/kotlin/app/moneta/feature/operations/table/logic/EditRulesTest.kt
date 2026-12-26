package app.moneta.feature.operations.table.logic

import app.moneta.core.model.operation.Operation
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.feed.recurringId
import app.moneta.feature.operations.feed.today
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FORM = "form"
private const val YES = "yes"
private const val NO = "no"

/** Category, payee, comment, amount, date, account, tags — the order of [EditField]. */
class EditRulesTest {

    private fun row(operation: Operation, linkedToGoal: Boolean = false): List<String> = EditField.entries.map { field ->
        when (EditRules.access(operation, field, accountsById, today, linkedToGoal)) {
            EditAccess.Allowed -> YES
            is EditAccess.InForm -> FORM
            is EditAccess.None -> NO
        }
    }

    @Test
    fun `WHEN operation is an expense EXPECT every field allowed`() {
        // Prepare
        val expected = List(7) { YES }

        // Do
        val actual = row(expense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is an income EXPECT every field allowed`() {
        // Prepare
        val expected = List(7) { YES }

        // Do
        val actual = row(income)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN purchase is in another currency EXPECT amount, date and account only in the form`() {
        // Prepare
        val expected = listOf(YES, YES, YES, FORM, FORM, FORM, YES)

        // Do
        val actual = row(foreignPurchase)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer leaves the budget EXPECT category allowed, amount and account only in the form`() {
        // Prepare
        val expected = listOf(YES, NO, YES, FORM, YES, FORM, YES)

        // Do
        val actual = row(transferOut)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer stays inside the budget or comes into it EXPECT no category`() {
        // Prepare
        val transfer = listOf(NO, NO, YES, FORM, YES, FORM, YES)
        val expected = listOf(transfer, transfer)

        // Do
        val actual = listOf(row(transferInside), row(transferBack))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer is between currencies EXPECT amount only in the form and date allowed`() {
        // Prepare
        val expected = listOf(NO, NO, YES, FORM, YES, FORM, YES)

        // Do
        val actual = row(exchange)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is given from a budget account EXPECT category allowed, person and amount only in the form`() {
        // Prepare
        val expected = listOf(YES, FORM, YES, FORM, YES, FORM, YES)

        // Do
        val actual = row(givenDebt)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is received or given outside the budget EXPECT no category`() {
        // Prepare
        val debt = listOf(NO, FORM, YES, FORM, YES, FORM, YES)
        val expected = listOf(debt, debt)

        // Do
        val actual = listOf(row(receivedDebt), row(givenFromDeposit))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is reconciled EXPECT amount, date and account only in the form`() {
        // Prepare
        val expected = listOf(
            listOf(YES, YES, YES, FORM, FORM, FORM, YES),
            listOf(YES, NO, YES, FORM, FORM, FORM, YES),
            listOf(NO, FORM, YES, FORM, FORM, FORM, YES),
        )

        // Do
        val actual = listOf(reconciledExpense, transferOut.copy(reconciled = true), receivedDebt.copy(reconciled = true)).map { row(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation was posted from a rule EXPECT the same fields as of an ordinary one`() {
        // Prepare
        val expected = row(expense)

        // Do
        val actual = row(expense.copy(recurringOperationId = recurringId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT date only in the form`() {
        // Prepare
        val expected = listOf(YES, YES, YES, YES, FORM, YES, YES)

        // Do
        val actual = row(futureExpense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is linked to a goal EXPECT account only in the form`() {
        // Prepare
        val expected = listOf(YES, YES, YES, YES, YES, FORM, YES)

        // Do
        val actual = row(expense, linkedToGoal = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category mode is asked EXPECT the one the entry form has`() {
        // Prepare
        val expected = listOf(
            CategoryMode.Expense, CategoryMode.Income, CategoryMode.TransferOptional, CategoryMode.None,
            CategoryMode.TransferOptional, CategoryMode.None, CategoryMode.None,
        )

        // Do
        val actual = listOf(expense, income, transferOut, transferInside, givenDebt, givenFromDeposit, receivedDebt)
            .map { EditRules.categoryMode(it.details, accountsById) }

        // Check
        assertEquals(expected, actual)
    }
}
