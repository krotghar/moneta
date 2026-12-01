package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenMerchant
import app.moneytracker.imports.zenmoney.dto.ZenReminder
import app.moneytracker.imports.zenmoney.dto.ZenReminderMarker
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.MappedDeletedOperation
import app.moneytracker.imports.zenmoney.model.MappedDetails
import app.moneytracker.imports.zenmoney.model.MappedOperation
import app.moneytracker.imports.zenmoney.model.MappedSkip
import app.moneytracker.imports.zenmoney.model.PayeeRef
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val today = LocalDate(2026, 1, 15)
private val mapper = DefaultZenmoneyMapper()

private val baseDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "RUB"), ZenInstrument(2, "USD")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1)),
    account = listOf(
        ZenAccount(id = "acc-rub-1", title = "Wallet", type = "cash", instrument = 1, inBalance = true),
        ZenAccount(id = "acc-rub-2", title = "Card", type = "ccard", instrument = 1, inBalance = true),
        ZenAccount(id = "acc-usd", title = "Dollars", type = "cash", instrument = 2, inBalance = true),
        ZenAccount(id = "acc-debt", title = "Debts", type = "debt", instrument = 1),
        ZenAccount(id = "acc-tracking", title = "Tracking", type = "checking", instrument = 1, inBalance = false),
    ),
    tag = listOf(
        ZenTag(id = "tag-food", title = "Food", showOutcome = true),
        ZenTag(id = "tag-cafe", title = "Cafe"),
    ),
    merchant = listOf(ZenMerchant(id = "m-1", title = "Corner shop")),
)

private val expenseTx = ZenTransaction(
    id = "tx-expense",
    date = "2024-03-05",
    created = 1_700_000_000,
    changed = 1_700_000_100,
    income = ZenAmount("0"),
    outcome = ZenAmount("250.5"),
    incomeAccount = "acc-rub-1",
    outcomeAccount = "acc-rub-1",
    incomeInstrument = 1,
    outcomeInstrument = 1,
)

private val expectedExpense = MappedOperation(
    zenId = "tx-expense",
    date = LocalDate(2024, 3, 5),
    details = MappedDetails.Expense("acc-rub-1", 25050, null, null),
    comment = null,
    labelZenIds = emptyList(),
    originalPayee = null,
    recurringZenId = null,
    zenCreated = Instant.fromEpochSeconds(1_700_000_000),
    zenChanged = Instant.fromEpochSeconds(1_700_000_100),
)

private val expenseInDollarsTx = expenseTx.copy(opOutcome = ZenAmount("3.25"), opOutcomeInstrument = 2)
private val incomeInDollarsTx = expenseTx.copy(
    id = "tx-income",
    income = ZenAmount("1000"),
    outcome = ZenAmount("0"),
    opIncome = ZenAmount("12"),
    opIncomeInstrument = 2,
)

private val incomeTx = expenseTx.copy(
    id = "tx-income",
    income = ZenAmount("1000"),
    outcome = ZenAmount("0"),
)

private val transferTx = expenseTx.copy(
    id = "tx-transfer",
    income = ZenAmount("40"),
    outcome = ZenAmount("40"),
    incomeAccount = "acc-rub-2",
)

private val currencyTransferTx = expenseTx.copy(
    id = "tx-fx",
    income = ZenAmount("900"),
    outcome = ZenAmount("10"),
    outcomeAccount = "acc-usd",
    outcomeInstrument = 2,
)

private val debtGivenTx = expenseTx.copy(
    id = "tx-debt-given",
    income = ZenAmount("500"),
    outcome = ZenAmount("500"),
    incomeAccount = "acc-debt",
    merchant = "m-1",
)

private val debtReceivedTx = expenseTx.copy(
    id = "tx-debt-received",
    income = ZenAmount("300"),
    outcome = ZenAmount("300"),
    incomeAccount = "acc-rub-1",
    outcomeAccount = "acc-debt",
    payee = "Neighbor",
)

private val recurringReminder = ZenReminder(
    id = "rem-1",
    interval = "month",
    step = 1,
    startDate = "2024-01-01",
    outcome = ZenAmount("100"),
    income = ZenAmount("0"),
    outcomeAccount = "acc-rub-1",
    incomeAccount = "acc-rub-1",
    outcomeInstrument = 1,
    incomeInstrument = 1,
)

class OperationMappingTest {

    @Test
    fun `WHEN only outcome is positive EXPECT expense`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx))
        val expected = listOf(expectedExpense)

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only income is positive EXPECT income`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(incomeTx))
        val expected = listOf(
            expectedExpense.copy(zenId = "tx-income", details = MappedDetails.Income("acc-rub-1", 100000, null, null)),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts differ and both amounts are positive EXPECT transfer from outcome account`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(transferTx))
        val expected = listOf(
            expectedExpense.copy(
                zenId = "tx-transfer",
                details = MappedDetails.Transfer("acc-rub-1", 4000, "acc-rub-2", 4000, null),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer is between currencies EXPECT different amounts kept`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(currencyTransferTx))
        val expected = listOf(
            expectedExpense.copy(
                zenId = "tx-fx",
                details = MappedDetails.Transfer("acc-usd", 1000, "acc-rub-1", 90000, null),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same currency transfer has different amounts EXPECT skipped`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(transferTx.copy(income = ZenAmount("39"))))
        val expected = Pair(emptyList<MappedOperation>(), listOf(MappedSkip(EntityKind.OPERATION, SkipReason.UNSUPPORTED_SHAPE)))

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.skips)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income goes to debt account EXPECT given debt with merchant counterparty`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(debtGivenTx))
        val expected = listOf(
            expectedExpense.copy(
                zenId = "tx-debt-given",
                details = MappedDetails.Debt("acc-rub-1", 50000, DebtDirection.GIVEN, PayeeRef.Merchant("m-1")),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN outcome comes from debt account EXPECT received debt with payee text counterparty`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(debtReceivedTx))
        val expected = listOf(
            expectedExpense.copy(
                zenId = "tx-debt-received",
                details = MappedDetails.Debt("acc-rub-1", 30000, DebtDirection.RECEIVED, PayeeRef.Name("Neighbor")),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt has no counterparty EXPECT skipped`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(debtGivenTx.copy(merchant = null)))
        val expected = Pair(emptyList<MappedOperation>(), listOf(MappedSkip(EntityKind.OPERATION, SkipReason.COUNTERPARTY_MISSING)))

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.skips)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt operation has tags EXPECT no category and no labels`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(debtGivenTx.copy(tag = listOf("tag-food", "tag-cafe"))))
        val expected = listOf(
            expectedExpense.copy(
                zenId = "tx-debt-given",
                details = MappedDetails.Debt("acc-rub-1", 50000, DebtDirection.GIVEN, PayeeRef.Merchant("m-1")),
                labelZenIds = emptyList(),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has two tags EXPECT first as category and second as label`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(tag = listOf("tag-food", "tag-cafe"))))
        val expected = listOf(
            expectedExpense.copy(
                details = MappedDetails.Expense("acc-rub-1", 25050, "tag-food", null),
                labelZenIds = listOf("tag-cafe"),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has no tags EXPECT null category`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(tag = null)))
        val expected = null

        // Do
        val actual = (mapper.map(diff, emptySet(), today).operations.single().details as MappedDetails.Expense).categoryZenId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has original payee and comment EXPECT both kept as is`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(originalPayee = "SHOP 42", comment = "weekly")))
        val expected = listOf(expectedExpense.copy(originalPayee = "SHOP 42", comment = "weekly"))

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is deleted EXPECT it only in deleted list`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(deleted = true)))
        val expected = Pair(
            emptyList<MappedOperation>(),
            listOf(MappedDeletedOperation("tx-expense", Instant.fromEpochSeconds(1_700_000_100))),
        )

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.deletedOperations)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts are not positive on both sides EXPECT skipped as unsupported`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(outcome = ZenAmount("0"))))
        val expected = listOf(MappedSkip(EntityKind.OPERATION, SkipReason.UNSUPPORTED_SHAPE))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is negative EXPECT skipped as invalid amount`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(outcome = ZenAmount("-5"))))
        val expected = listOf(MappedSkip(EntityKind.OPERATION, SkipReason.INVALID_AMOUNT))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN instrument differs from account currency EXPECT skipped as currency mismatch`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(outcomeInstrument = 2)))
        val expected = listOf(MappedSkip(EntityKind.OPERATION, SkipReason.CURRENCY_MISMATCH))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is not imported EXPECT operation skipped`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(outcomeAccount = "acc-missing")))
        val expected = listOf(MappedSkip(EntityKind.OPERATION, SkipReason.ACCOUNT_NOT_IMPORTED))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN marker points to selected recurring EXPECT operation linked`() {
        // Prepare
        val diff = baseDiff.copy(
            reminder = listOf(recurringReminder),
            reminderMarker = listOf(ZenReminderMarker(id = "mk-1", reminder = "rem-1")),
            transaction = listOf(expenseTx.copy(reminderMarker = "mk-1")),
        )
        val expected = listOf(expectedExpense.copy(recurringZenId = "rem-1"))

        // Do
        val actual = mapper.map(diff, setOf("rem-1"), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN marker points to unselected recurring EXPECT operation not linked`() {
        // Prepare
        val diff = baseDiff.copy(
            reminder = listOf(recurringReminder),
            reminderMarker = listOf(ZenReminderMarker(id = "mk-1", reminder = "rem-1")),
            transaction = listOf(expenseTx.copy(reminderMarker = "mk-1")),
        )
        val expected = listOf(expectedExpense)

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount has a third fractional digit EXPECT rounded warning`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(outcome = ZenAmount("1.005"))))
        val expected = listOf(ImportWarning(ImportWarningKind.AMOUNTS_ROUNDED, 1))

        // Do
        val actual = mapper.map(diff, emptySet(), today).warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is float with exponent EXPECT normalized minor units in operation`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseTx.copy(outcome = ZenAmount("1.0E7"))))
        val expected = 1_000_000_000L

        // Do
        val actual = (mapper.map(diff, emptySet(), today).operations.single().details as MappedDetails.Expense).amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations exist EXPECT first operation date of live ones`() {
        // Prepare
        val diff = baseDiff.copy(
            transaction = listOf(
                expenseTx.copy(id = "a", date = "2024-05-01"),
                expenseTx.copy(id = "b", date = "2023-02-10"),
                expenseTx.copy(id = "c", date = "2020-01-01", deleted = true),
            ),
        )
        val expected = LocalDate(2023, 2, 10)

        // Do
        val actual = mapper.map(diff, emptySet(), today).firstOperationDate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes from tracking account to budget account EXPECT tags as labels and a warning`() {
        // Prepare
        val diff = baseDiff.copy(
            transaction = listOf(
                transferTx.copy(
                    id = "tx-track",
                    outcomeAccount = "acc-tracking",
                    incomeAccount = "acc-rub-1",
                    tag = listOf("tag-food", "tag-cafe", "tag-unknown"),
                ),
            ),
        )
        val expected = Pair(
            listOf(
                expectedExpense.copy(
                    zenId = "tx-track",
                    details = MappedDetails.Transfer("acc-tracking", 4000, "acc-rub-1", 4000, null),
                    labelZenIds = listOf("tag-food", "tag-cafe"),
                ),
            ),
            listOf(ImportWarning(ImportWarningKind.TRANSFER_TAGS_AS_LABELS, 1)),
        )

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes from budget account to tracking account EXPECT category kept and no warning`() {
        // Prepare
        val diff = baseDiff.copy(
            transaction = listOf(
                transferTx.copy(
                    id = "tx-back",
                    outcomeAccount = "acc-rub-1",
                    incomeAccount = "acc-tracking",
                    tag = listOf("tag-food"),
                ),
            ),
        )
        val expected = Pair(
            listOf(
                expectedExpense.copy(
                    zenId = "tx-back",
                    details = MappedDetails.Transfer("acc-rub-1", 4000, "acc-tracking", 4000, "tag-food"),
                ),
            ),
            emptyList<ImportWarning>(),
        )

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes between budget accounts with a tag EXPECT category kept and no warning`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(transferTx.copy(id = "tx-both", tag = listOf("tag-food"))))
        val expected = Pair(
            listOf(
                expectedExpense.copy(
                    zenId = "tx-both",
                    details = MappedDetails.Transfer("acc-rub-1", 4000, "acc-rub-2", 4000, "tag-food"),
                ),
            ),
            emptyList<ImportWarning>(),
        )

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes from tracking account to budget account without tags EXPECT no warning`() {
        // Prepare
        val diff = baseDiff.copy(
            transaction = listOf(
                transferTx.copy(id = "tx-plain", outcomeAccount = "acc-tracking", incomeAccount = "acc-rub-1"),
            ),
        )
        val expected = Pair(
            listOf(
                expectedExpense.copy(
                    zenId = "tx-plain",
                    details = MappedDetails.Transfer("acc-tracking", 4000, "acc-rub-1", 4000, null),
                ),
            ),
            emptyList<ImportWarning>(),
        )

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.operations, result.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense has amount in another currency EXPECT original amount`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(expenseInDollarsTx))
        val expected = listOf(
            expectedExpense.copy(
                details = MappedDetails.Expense("acc-rub-1", 25050, null, null, Money(325, CurrencyCode("USD"))),
            ),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has amount in another currency EXPECT original amount`() {
        // Prepare
        val diff = baseDiff.copy(transaction = listOf(incomeInDollarsTx))
        val expected = MappedDetails.Income("acc-rub-1", 100000, null, null, Money(1_200, CurrencyCode("USD")))

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations.single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN original amount is in account currency or of unknown instrument EXPECT operation without it`() {
        // Prepare
        val diff = baseDiff.copy(
            transaction = listOf(
                expenseTx.copy(id = "tx-same", opOutcome = ZenAmount("250.5"), opOutcomeInstrument = 1),
                expenseTx.copy(id = "tx-unknown", opOutcome = ZenAmount("3"), opOutcomeInstrument = 99),
                expenseTx.copy(id = "tx-zero", opOutcome = ZenAmount("0"), opOutcomeInstrument = 2),
            ),
        )
        val expected = listOf(
            MappedDetails.Expense("acc-rub-1", 25050, null, null),
            MappedDetails.Expense("acc-rub-1", 25050, null, null),
            MappedDetails.Expense("acc-rub-1", 25050, null, null),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).operations.map { it.details }

        // Check
        assertEquals(expected, actual)
    }
}
