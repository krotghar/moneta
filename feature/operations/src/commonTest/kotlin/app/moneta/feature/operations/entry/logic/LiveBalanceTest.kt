package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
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
private val today = LocalDate(2026, 11, 30)
private val tomorrow = LocalDate(2026, 12, 1)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val cashId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val usdId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val cash = Account(cashId, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val usdCard = Account(usdId, "Card USD", AccountType.CARD, USD, true, false, Money(0, USD), today, null, null, meta)
private val accounts = listOf(card, cash, usdCard)
private val balances = mapOf(
    cardId to Money(41_285_000, AMD),
    cashId to Money(5_000_000, AMD),
    usdId to Money(124_015, USD),
)

private val expenseDraft = EntryDraft.empty(today, cardId, null).copy(amount = AmountExpression.ofMinor(1_840_000, 2))
private val incomeDraft = expenseDraft.copy(kind = EntryKind.Income)
private val transferDraft = expenseDraft.copy(kind = EntryKind.Transfer, toAccountId = cashId)
private val fxTransferDraft = transferDraft.copy(toAccountId = usdId, toAmount = AmountExpression.ofMinor(4_700, 2))
private val foreignDraft = expenseDraft.copy(
    amount = AmountExpression.ofMinor(2_500, 2),
    currency = USD,
    toAmount = AmountExpression.ofMinor(972_500, 2),
    conversionSource = ConversionSource.BANK_NONCASH,
)
private val storedExpense = Operation(
    OperationId(Uuid.fromLongs(4, 1)), today,
    OperationDetails.Expense(cardId, 630_000, null, null),
    null, emptySet(), null, null, null, meta,
)
private val storedTransfer = storedExpense.copy(details = OperationDetails.Transfer(cardId, 1_000_000, cashId, 1_000_000, null))

class LiveBalanceTest {

    @Test
    fun `WHEN expense amount typed EXPECT balance minus amount`() {
        // Prepare
        val expected = Money(39_445_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft, accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income amount typed EXPECT balance plus amount`() {
        // Prepare
        val expected = Money(43_125_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, incomeDraft, accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is empty EXPECT balance as is`() {
        // Prepare
        val expected = Money(41_285_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft.copy(amount = AmountExpression()), accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is an expression EXPECT balance minus its value`() {
        // Prepare
        val expression = AmountExpression(listOf("1000", "500"), listOf(AmountOperator.Plus))
        val expected = Money(41_135_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft.copy(amount = expression), accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression ends with an operator EXPECT balance minus its value so far`() {
        // Prepare
        val expression = AmountExpression(listOf("1000", ""), listOf(AmountOperator.Minus))
        val expected = Money(41_185_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft.copy(amount = expression), accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense is larger than balance EXPECT negative balance`() {
        // Prepare
        val expected = Money(-8_715_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft.copy(amount = AmountExpression.ofMinor(50_000_000, 2)), accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer in one currency EXPECT source down and destination up`() {
        // Prepare
        val expected = listOf(Money(39_445_000, AMD), Money(6_840_000, AMD))

        // Do
        val actual = listOf(cardId, cashId).map { LiveBalance.of(it, transferDraft, accounts, balances, null, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies EXPECT destination up by credited amount`() {
        // Prepare
        val expected = listOf(Money(39_445_000, AMD), Money(128_715, USD))

        // Do
        val actual = listOf(cardId, usdId).map { LiveBalance.of(it, fxTransferDraft, accounts, balances, null, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies has no credited amount EXPECT only source moves`() {
        // Prepare
        val draft = fxTransferDraft.copy(toAmount = AmountExpression())
        val expected = listOf(Money(39_445_000, AMD), Money(124_015, USD))

        // Do
        val actual = listOf(cardId, usdId).map { LiveBalance.of(it, draft, accounts, balances, null, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN purchase in another currency has amount in account currency EXPECT balance minus that amount`() {
        // Prepare
        val expected = Money(40_312_500, AMD)

        // Do
        val actual = LiveBalance.of(cardId, foreignDraft, accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN purchase in another currency has no amount in account currency EXPECT balance as is`() {
        // Prepare
        val expected = Money(41_285_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, foreignDraft.copy(toAmount = AmountExpression()), accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited expense keeps its amount EXPECT balance as is`() {
        // Prepare
        val draft = expenseDraft.copy(amount = AmountExpression.ofMinor(630_000, 2))
        val expected = Money(41_285_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, draft, accounts, balances, storedExpense, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited expense gets another amount EXPECT balance changed by the difference`() {
        // Prepare
        val expected = Money(40_075_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft, accounts, balances, storedExpense, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited expense moves to another account EXPECT new account minus full amount`() {
        // Prepare
        val expected = Money(3_160_000, AMD)

        // Do
        val actual = LiveBalance.of(cashId, expenseDraft.copy(accountId = cashId), accounts, balances, storedExpense, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited expense is dated after today EXPECT stored amount not taken back`() {
        // Prepare
        val expected = Money(39_445_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft, accounts, balances, storedExpense.copy(date = tomorrow), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited transfer gets another amount EXPECT both accounts changed by the difference`() {
        // Prepare
        val expected = listOf(Money(40_445_000, AMD), Money(5_840_000, AMD))

        // Do
        val actual = listOf(cardId, cashId).map { LiveBalance.of(it, transferDraft, accounts, balances, storedTransfer, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new expense dated after today EXPECT balance as is`() {
        // Prepare
        val expected = Money(41_285_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft.copy(date = tomorrow), accounts, balances, null, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counted operation is moved after today EXPECT balance without it and without the typed amount`() {
        // Prepare
        val expected = Money(41_285_000 + 630_000, AMD)

        // Do
        val actual = LiveBalance.of(cardId, expenseDraft.copy(date = tomorrow), accounts, balances, storedExpense, today)

        // Check
        assertEquals(expected, actual)
    }
}
