package app.moneta.imports.statement.reconcile

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementRow
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val account = AccountId(Uuid.parse("00000000-0000-0000-0000-00000000a001"))
private val otherAccount = AccountId(Uuid.parse("00000000-0000-0000-0000-00000000a002"))
private val person = PayeeId(Uuid.parse("00000000-0000-0000-0000-00000000b001"))
private val timestamp = Instant.fromEpochSeconds(1_700_000_000)
private val meta = RecordMeta(timestamp, timestamp, null, AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000c001")))

private val nov1 = LocalDate(2026, 11, 1)
private val oct30 = LocalDate(2026, 10, 30)
private val oct31 = LocalDate(2026, 10, 31)
private val nov10 = LocalDate(2026, 11, 10)
private val nov11 = LocalDate(2026, 11, 11)
private val nov12 = LocalDate(2026, 11, 12)
private val nov13 = LocalDate(2026, 11, 13)
private val nov14 = LocalDate(2026, 11, 14)
private val nov15 = LocalDate(2026, 11, 15)
private val nov20 = LocalDate(2026, 11, 20)
private val nov21 = LocalDate(2026, 11, 21)
private val nov26 = LocalDate(2026, 11, 26)
private val nov27 = LocalDate(2026, 11, 27)

private val baseRow = StatementRow(
    index = 0,
    operationDate = nov10,
    postingDate = nov10,
    amount = Money(-10_000, amd),
    original = null,
    rate = null,
    counterparty = "SHOP",
    description = "",
    isBankFee = false,
)
private val incomeRow = baseRow.copy(index = 1, amount = Money(25_000, amd))

private val baseStatement = Statement(
    fileName = "statement.xls",
    currency = amd,
    cardLast4 = null,
    period = nov1..LocalDate(2026, 11, 30),
    opening = Money(0, amd),
    inflow = Money(0, amd),
    outflow = Money(0, amd),
    closing = Money(0, amd),
    rows = listOf(baseRow),
)

private val baseOperation = Operation(
    id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000001")),
    date = nov10,
    details = OperationDetails.Expense(account, 10_000, null, null),
    comment = null,
    tagIds = emptySet(),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = meta,
)
private val secondOperation = baseOperation.copy(id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000002")))

private val zero = Money(0, amd)

private fun emptyReconciliation(matched: List<MatchedPair>) = Reconciliation(
    missingInApp = emptyList(),
    missingInStatement = emptyList(),
    matched = matched,
    missingInAppTotal = zero,
    missingInStatementTotal = zero,
)

class ReconcilerTest {

    @Test
    fun `WHEN operation has same amount and date EXPECT matched pair`() {
        // Prepare
        val expected = emptyReconciliation(listOf(MatchedPair(baseRow, baseOperation)))

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(baseOperation), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date differs by three days EXPECT matched pair`() {
        // Prepare
        val operation = baseOperation.copy(date = nov13)
        val expected = emptyReconciliation(listOf(MatchedPair(baseRow, operation)))

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(operation), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date differs by four days EXPECT both sides unmatched`() {
        // Prepare
        val operation = baseOperation.copy(date = nov14)
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(baseRow, null)),
            missingInStatement = listOf(MissingOperation(operation, Money(-10_000, amd), false, null)),
            matched = emptyList(),
            missingInAppTotal = Money(-10_000, amd),
            missingInStatementTotal = Money(-10_000, amd),
        )

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(operation), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only posting date is close EXPECT matched pair`() {
        // Prepare
        val row = baseRow.copy(postingDate = nov12)
        val operation = baseOperation.copy(date = nov15)
        val expected = emptyReconciliation(listOf(MatchedPair(row, operation)))

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(row)), account, amd, listOf(operation), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two operations fit one row EXPECT the nearest date matched and the other left`() {
        // Prepare
        val far = baseOperation.copy(date = nov12)
        val near = secondOperation
        val expected = Reconciliation(
            missingInApp = emptyList(),
            missingInStatement = listOf(MissingOperation(far, Money(-10_000, amd), false, null)),
            matched = listOf(MatchedPair(baseRow, near)),
            missingInAppTotal = zero,
            missingInStatementTotal = Money(-10_000, amd),
        )

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(far, near), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two rows fit one operation EXPECT the nearest row matched and the other missing`() {
        // Prepare
        val farRow = baseRow.copy(index = 0, operationDate = nov10, postingDate = nov10)
        val nearRow = baseRow.copy(index = 1, operationDate = nov12, postingDate = nov12)
        val operation = baseOperation.copy(date = nov12)
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(farRow, null)),
            missingInStatement = emptyList(),
            matched = listOf(MatchedPair(nearRow, operation)),
            missingInAppTotal = Money(-10_000, amd),
            missingInStatementTotal = zero,
        )

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(farRow, nearRow)), account, amd, listOf(operation), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has the amount of an expense row EXPECT no match`() {
        // Prepare
        val income = baseOperation.copy(details = OperationDetails.Income(account, 10_000, null, null))
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(baseRow, null)),
            missingInStatement = listOf(MissingOperation(income, Money(10_000, amd), false, null)),
            matched = emptyList(),
            missingInAppTotal = Money(-10_000, amd),
            missingInStatementTotal = Money(10_000, amd),
        )

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(income), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfers go out and in EXPECT both matched with own side amount`() {
        // Prepare
        val transferOut = baseOperation.copy(
            details = OperationDetails.Transfer(account, 10_000, otherAccount, 3, null),
        )
        val transferIn = secondOperation.copy(
            details = OperationDetails.Transfer(otherAccount, 7, account, 25_000, null),
        )
        val expected = emptyReconciliation(
            listOf(MatchedPair(baseRow, transferOut), MatchedPair(incomeRow, transferIn)),
        )

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(baseRow, incomeRow)),
            account, amd, listOf(transferOut, transferIn), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debts are given and received EXPECT signs by direction`() {
        // Prepare
        val given = baseOperation.copy(
            details = OperationDetails.Debt(account, 10_000, DebtDirection.GIVEN, person),
        )
        val received = secondOperation.copy(
            details = OperationDetails.Debt(account, 25_000, DebtDirection.RECEIVED, person),
        )
        val expected = emptyReconciliation(listOf(MatchedPair(baseRow, given), MatchedPair(incomeRow, received)))

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(baseRow, incomeRow)),
            account, amd, listOf(given, received), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount differs by exactly ten percent EXPECT suggestion on both sides`() {
        // Prepare
        val operation = baseOperation.copy(details = OperationDetails.Expense(account, 11_000, null, null))
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(baseRow, operation)),
            missingInStatement = listOf(MissingOperation(operation, Money(-11_000, amd), false, baseRow)),
            matched = emptyList(),
            missingInAppTotal = Money(-10_000, amd),
            missingInStatementTotal = Money(-11_000, amd),
        )

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(operation), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount differs by more than ten percent EXPECT no suggestion`() {
        // Prepare
        val operation = baseOperation.copy(details = OperationDetails.Expense(account, 11_001, null, null))
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(baseRow, null)),
            missingInStatement = listOf(MissingOperation(operation, Money(-11_001, amd), false, null)),
            matched = emptyList(),
            missingInAppTotal = Money(-10_000, amd),
            missingInStatementTotal = Money(-11_001, amd),
        )

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(operation), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one similar operation fits two rows EXPECT it suggested to the first row only`() {
        // Prepare
        val secondRow = baseRow.copy(index = 1, amount = Money(-10_200, amd))
        val operation = baseOperation.copy(details = OperationDetails.Expense(account, 10_100, null, null))
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(baseRow, operation), MissingRow(secondRow, null)),
            missingInStatement = listOf(MissingOperation(operation, Money(-10_100, amd), false, baseRow)),
            matched = emptyList(),
            missingInAppTotal = Money(-20_200, amd),
            missingInStatementTotal = Money(-10_100, amd),
        )

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(baseRow, secondRow)), account, amd, listOf(operation), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are dated near the end of the period EXPECT end of period flag`() {
        // Prepare
        val lastDays = baseOperation.copy(date = nov27)
        val before = secondOperation.copy(date = nov26)
        val expected = Reconciliation(
            missingInApp = emptyList(),
            missingInStatement = listOf(
                MissingOperation(lastDays, Money(-10_000, amd), true, null),
                MissingOperation(before, Money(-10_000, amd), false, null),
            ),
            matched = emptyList(),
            missingInAppTotal = zero,
            missingInStatementTotal = Money(-20_000, amd),
        )

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = emptyList()), account, amd, listOf(before, lastDays), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated before the period EXPECT it matches a first-days row but is not missing`() {
        // Prepare
        val row = baseRow.copy(operationDate = nov1, postingDate = nov1)
        val matchingOperation = baseOperation.copy(date = oct31)
        val strayOperation = secondOperation.copy(
            date = oct30,
            details = OperationDetails.Expense(account, 5_000, null, null),
        )
        val expected = emptyReconciliation(listOf(MatchedPair(row, matchingOperation)))

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(row)),
            account, amd, listOf(strayOperation, matchingOperation), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation is dated before the period EXPECT it is not a candidate`() {
        // Prepare
        val row = baseRow.copy(operationDate = nov1, postingDate = nov1)
        val oldOperation = baseOperation.copy(date = oct31, reconciled = true)
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(row, null)),
            missingInStatement = emptyList(),
            matched = emptyList(),
            missingInAppTotal = Money(-10_000, amd),
            missingInStatementTotal = zero,
        )

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(row)), account, amd, listOf(oldOperation), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row is ignored and operation is kept EXPECT both hidden`() {
        // Prepare
        val operation = baseOperation.copy(
            date = nov20,
            details = OperationDetails.Expense(account, 7_000, null, null),
        )
        val expected = emptyReconciliation(emptyList())

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(operation), setOf(0), setOf(operation.id))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several rows and operations are unmatched EXPECT sorted lists and tab totals`() {
        // Prepare
        val olderRow = baseRow
        val newerRow = incomeRow.copy(operationDate = nov12, postingDate = nov12)
        val expense = baseOperation.copy(date = nov20, details = OperationDetails.Expense(account, 3_000, null, null))
        val income = secondOperation.copy(date = nov21, details = OperationDetails.Income(account, 2_000, null, null))
        val expected = Reconciliation(
            missingInApp = listOf(MissingRow(newerRow, null), MissingRow(olderRow, null)),
            missingInStatement = listOf(
                MissingOperation(income, Money(2_000, amd), false, null),
                MissingOperation(expense, Money(-3_000, amd), false, null),
            ),
            matched = emptyList(),
            missingInAppTotal = Money(15_000, amd),
            missingInStatementTotal = Money(-1_000, amd),
        )

        // Do
        val actual = reconcile(
            baseStatement.copy(rows = listOf(olderRow, newerRow)),
            account, amd, listOf(expense, income), emptySet(), emptySet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ignored row has a matching operation EXPECT matched pair`() {
        // Prepare
        val expected = emptyReconciliation(listOf(MatchedPair(baseRow, baseOperation)))

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(baseOperation), setOf(0), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation is dated inside the period EXPECT it is still a candidate`() {
        // Prepare
        val reconciledOperation = baseOperation.copy(reconciled = true)
        val expected = emptyReconciliation(listOf(MatchedPair(baseRow, reconciledOperation)))

        // Do
        val actual = reconcile(baseStatement, account, amd, listOf(reconciledOperation), emptySet(), emptySet())

        // Check
        assertEquals(expected, actual)
    }
}
