package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val date = LocalDate(2026, 11, 30)

private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val cashId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val usdId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), date, null, null, meta)
private val cash = Account(cashId, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), date, null, null, meta)
private val deposit = Account(depositId, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), date, null, null, meta)
private val usdCard = Account(usdId, "Card USD", AccountType.CARD, USD, true, false, Money(0, USD), date, null, null, meta)
private val accounts = listOf(card, cash, deposit, usdCard)

private val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val payeeId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val tagId = TagId(Uuid.parse("00000000-0000-0000-0000-000000000051"))

private val emptyDraft = EntryDraft.empty(date, cardId, null)
private val expenseDraft = emptyDraft.copy(
    amount = AmountExpression.ofMinor(1_840_000, 2),
    categoryId = foodId,
    payeeId = payeeId,
    tagIds = setOf(tagId),
    comment = "  milk  ",
)
private val incomeDraft = expenseDraft.copy(kind = EntryKind.Income)
private val transferDraft = emptyDraft.copy(
    kind = EntryKind.Transfer,
    toAccountId = cashId,
    amount = AmountExpression.ofMinor(5_000_000, 2),
    categoryId = foodId,
    payeeId = payeeId,
)
private val fxDraft = transferDraft.copy(
    accountId = usdId,
    toAccountId = cardId,
    amount = AmountExpression.ofMinor(50_000, 2),
    toAmount = AmountExpression.ofMinor(19_375_000, 2),
    categoryId = null,
)

private val expenseInput = OperationInput(
    date,
    OperationDetails.Expense(cardId, 1_840_000, foodId, payeeId),
    "milk",
    setOf(tagId),
)
private val incomeInput = OperationInput(
    date,
    OperationDetails.Income(cardId, 1_840_000, foodId, payeeId),
    "milk",
    setOf(tagId),
)
private val transferInput = OperationInput(date, OperationDetails.Transfer(cardId, 5_000_000, cashId, 5_000_000, null), null, emptySet())
private val fxInput = OperationInput(date, OperationDetails.Transfer(usdId, 50_000, cardId, 19_375_000, null), null, emptySet())

class EntryDraftTest {

    @Test
    fun `WHEN no account chosen EXPECT no account error`() {
        // Prepare
        val expected = EntryResult.Invalid(EntryError.NoAccount)

        // Do
        val actual = expenseDraft.copy(accountId = null).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is empty EXPECT no amount error`() {
        // Prepare
        val expected = EntryResult.Invalid(EntryError.NoAmount)

        // Do
        val actual = expenseDraft.copy(amount = AmountExpression()).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is zero EXPECT not positive error`() {
        // Prepare
        val expected = EntryResult.Invalid(EntryError.NotPositive)

        // Do
        val actual = expenseDraft.copy(amount = AmountExpression.ofMinor(0, 2)).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount overflows EXPECT too large error`() {
        // Prepare
        val huge = AmountExpression(List(100_000) { "999999999999" }, List(99_999) { AmountOperator.Plus })
        val expected = EntryResult.Invalid(EntryError.TooLarge)

        // Do
        val actual = expenseDraft.copy(amount = huge).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer to the same account EXPECT same account error`() {
        // Prepare
        val expected = EntryResult.Invalid(EntryError.SameAccount)

        // Do
        val actual = transferDraft.copy(toAccountId = cardId).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer has no destination EXPECT no account error`() {
        // Prepare
        val expected = EntryResult.Invalid(EntryError.NoAccount)

        // Do
        val actual = transferDraft.copy(toAccountId = null).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies has no second amount EXPECT no to amount error`() {
        // Prepare
        val expected = EntryResult.Invalid(EntryError.NoToAmount)

        // Do
        val actual = fxDraft.copy(toAmount = AmountExpression()).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense is valid EXPECT full input with trimmed comment`() {
        // Prepare
        val expected = EntryResult.Valid(expenseInput)

        // Do
        val actual = expenseDraft.toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is valid EXPECT income input`() {
        // Prepare
        val expected = EntryResult.Valid(incomeInput)

        // Do
        val actual = incomeDraft.toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comment is blank EXPECT null comment`() {
        // Prepare
        val draft = expenseDraft.copy(comment = "   ")

        // Do
        val actual = (draft.toInput(accounts) as EntryResult.Valid).input.comment

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN transfer in one currency between budget accounts EXPECT one amount and no category`() {
        // Prepare
        val expected = EntryResult.Valid(transferInput)

        // Do
        val actual = transferDraft.toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies EXPECT both amounts`() {
        // Prepare
        val expected = EntryResult.Valid(fxInput)

        // Do
        val actual = fxDraft.toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from budget to off-budget account has a category EXPECT category kept`() {
        // Prepare
        val expected = EntryResult.Valid(
            OperationInput(date, OperationDetails.Transfer(cardId, 5_000_000, depositId, 5_000_000, foodId), null, emptySet()),
        )

        // Do
        val actual = transferDraft.copy(toAccountId = depositId).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from off-budget to budget account has a category EXPECT category dropped`() {
        // Prepare
        val expected = EntryResult.Valid(
            OperationInput(date, OperationDetails.Transfer(depositId, 5_000_000, cardId, 5_000_000, null), null, emptySet()),
        )

        // Do
        val actual = transferDraft.copy(accountId = depositId, toAccountId = cardId).toInput(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense operation turned into draft and back EXPECT same input`() {
        // Prepare
        val operation = Operation(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000061")), date, expenseInput.details, "milk", setOf(tagId), null, null, null, meta)
        val expected = EntryResult.Valid(expenseInput)

        // Do
        val actual = EntryDraft.fromOperation(operation, accounts)?.toInput(accounts, isEdit = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income operation turned into draft and back EXPECT same input`() {
        // Prepare
        val operation = Operation(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000062")), date, incomeInput.details, "milk", setOf(tagId), null, null, null, meta)
        val expected = EntryResult.Valid(incomeInput)

        // Do
        val actual = EntryDraft.fromOperation(operation, accounts)?.toInput(accounts, isEdit = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer operation turned into draft and back EXPECT same input`() {
        // Prepare
        val operation = Operation(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000063")), date, transferInput.details, null, emptySet(), null, null, null, meta)
        val expected = EntryResult.Valid(transferInput)

        // Do
        val actual = EntryDraft.fromOperation(operation, accounts)?.toInput(accounts, isEdit = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies turned into draft and back EXPECT same input`() {
        // Prepare
        val operation = Operation(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000064")), date, fxInput.details, null, emptySet(), null, null, null, meta)
        val expected = EntryResult.Valid(fxInput)

        // Do
        val actual = EntryDraft.fromOperation(operation, accounts)?.toInput(accounts, isEdit = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt turned into draft EXPECT no draft`() {
        // Prepare
        val debt = Operation(
            OperationId(Uuid.parse("00000000-0000-0000-0000-000000000065")), date,
            OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, payeeId), null, emptySet(), null, null, null, meta,
        )

        // Do
        val actual = EntryDraft.fromOperation(debt, accounts)

        // Check
        assertNull(actual)
    }
}
