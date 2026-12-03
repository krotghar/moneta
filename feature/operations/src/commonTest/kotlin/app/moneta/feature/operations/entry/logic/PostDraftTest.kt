package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.entry.debt.DebtDraft
import app.moneta.feature.operations.entry.debt.DebtEntryKind
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 12, 1)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val usdId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val deposit = Account(depositId, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), today, null, null, meta)
private val usdCard = Account(usdId, "Card USD", AccountType.CARD, USD, true, false, Money(0, USD), today, null, null, meta)
private val accounts = listOf(card, deposit, usdCard)
private val utilitiesId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val landlordId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))

private val monthly = RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1)
private val expenseRule = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000099")),
    OperationDetails.Expense(cardId, 1_200_000, utilitiesId, landlordId),
    "Коммунальные",
    monthly,
    null,
    meta,
)
private val incomeRule = expenseRule.copy(details = OperationDetails.Income(cardId, 65_000_000, salaryId, null), comment = null)
private val transferRule = expenseRule.copy(details = OperationDetails.Transfer(cardId, 5_000_000, depositId, 5_000_000, null))

class PostDraftTest {

    @Test
    fun `WHEN draft made from expense rule EXPECT its account amount category payee and comment dated today`() {
        // Prepare
        val expected = EntryDraft.empty(today, cardId, utilitiesId).copy(
            amount = AmountExpression.ofMinor(1_200_000, 2),
            categoryTouched = true,
            payeeId = landlordId,
            comment = "Коммунальные",
        )

        // Do
        val actual = postDraft(expenseRule, today, accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft made from income rule EXPECT income kind with rule amount`() {
        // Prepare
        val expected = EntryDraft.empty(today, cardId, salaryId).copy(
            kind = EntryKind.Income,
            amount = AmountExpression.ofMinor(65_000_000, 2),
            categoryTouched = true,
        )

        // Do
        val actual = postDraft(incomeRule, today, accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft made from transfer rule EXPECT both accounts and both amounts`() {
        // Prepare
        val expected = EntryDraft.empty(today, cardId, null).copy(
            kind = EntryKind.Transfer,
            toAccountId = depositId,
            amount = AmountExpression.ofMinor(5_000_000, 2),
            toAmount = AmountExpression.ofMinor(5_000_000, 2),
            categoryTouched = true,
            comment = "Коммунальные",
        )

        // Do
        val actual = postDraft(transferRule, today, accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is over a debt EXPECT no draft`() {
        // Prepare
        val debtRule = expenseRule.copy(
            details = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, landlordId),
        )

        // Do
        val actual = postDraft(debtRule, today, accounts)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN typed amount is the rule amount EXPECT same`() {
        // Prepare
        val draft = requireNotNull(postDraft(expenseRule, today, accounts))
        val expected = PostChange.Same

        // Do
        val actual = postChange(draft, accounts, expenseRule)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount is higher EXPECT positive difference in account currency`() {
        // Prepare
        val draft = requireNotNull(postDraft(expenseRule, today, accounts)).copy(amount = AmountExpression.ofMinor(1_345_000, 2))
        val expected = PostChange.Differs(Money(145_000, AMD))

        // Do
        val actual = postChange(draft, accounts, expenseRule)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN paying account has another currency than the rule EXPECT nothing to compare`() {
        // Prepare
        val draft = requireNotNull(postDraft(expenseRule, today, accounts)).copy(accountId = usdId)

        // Do
        val actual = postChange(draft, accounts, expenseRule)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN rule takes typed amounts of transfer EXPECT both amounts replaced and accounts kept`() {
        // Prepare
        val typed = OperationDetails.Transfer(depositId, 7_000_000, cardId, 7_100_000, null)
        val expected = OperationDetails.Transfer(cardId, 7_000_000, depositId, 7_100_000, null)

        // Do
        val actual = transferRule.details.withAmountsOf(typed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt draft made from given debt rule EXPECT give with person account amount envelope and comment dated today`() {
        // Prepare
        val rule = expenseRule.copy(details = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, landlordId, utilitiesId))
        val expected = DebtDraft(
            kind = DebtEntryKind.GIVE,
            personId = landlordId,
            newPersonName = null,
            accountId = cardId,
            amount = AmountExpression.ofMinor(1_000, 2),
            date = today,
            categoryId = utilitiesId,
            comment = "Коммунальные",
        )

        // Do
        val actual = debtPostDraft(rule, today, accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt draft made from received debt rule EXPECT take without envelope`() {
        // Prepare
        val rule = expenseRule.copy(details = OperationDetails.Debt(cardId, 1_000, DebtDirection.RECEIVED, landlordId))
        val expected = DebtEntryKind.TAKE to null

        // Do
        val draft = debtPostDraft(rule, today, accounts)!!
        val actual = draft.kind to draft.categoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt draft made from expense rule EXPECT none`() {
        // Prepare
        val expected: DebtDraft? = null

        // Do
        val actual = debtPostDraft(expenseRule, today, accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule takes typed amount of a debt EXPECT only the amount replaced`() {
        // Prepare
        val rule = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, landlordId, utilitiesId)
        val typed = OperationDetails.Debt(cardId, 2_500, DebtDirection.GIVEN, landlordId, null)
        val expected = OperationDetails.Debt(cardId, 2_500, DebtDirection.GIVEN, landlordId, utilitiesId)

        // Do
        val actual = rule.withAmountsOf(typed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed debt amount differs from the rule EXPECT it differs`() {
        // Prepare
        val rule = expenseRule.copy(details = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, landlordId))
        val expected = true

        // Do
        val actual = debtAmountDiffers(rule, 2_500)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed debt amount equals the rule EXPECT it does not differ`() {
        // Prepare
        val rule = expenseRule.copy(details = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, landlordId))
        val expected = false

        // Do
        val actual = debtAmountDiffers(rule, 1_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no debt amount typed EXPECT it does not differ`() {
        // Prepare
        val rule = expenseRule.copy(details = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, landlordId))
        val expected = false

        // Do
        val actual = debtAmountDiffers(rule, 0)

        // Check
        assertEquals(expected, actual)
    }
}
