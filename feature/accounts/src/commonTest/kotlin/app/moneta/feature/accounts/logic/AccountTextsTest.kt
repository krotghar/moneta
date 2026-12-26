package app.moneta.feature.accounts.logic

import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.USD
import app.moneta.feature.accounts.cardUsd
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.depositAmdOffBudget
import app.moneta.feature.accounts.savingsAmdOffBudget
import app.moneta.feature.accounts.today
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val vacationId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1"))
private val vacation = Category(
    id = vacationId,
    parentId = null,
    name = "Отпуск",
    kind = CategoryKind.EXPENSE,
    archived = false,
    isSystem = false,
    color = null,
    icon = null,
    externalRef = null,
    meta = RecordMeta(
        Instant.fromEpochSeconds(0),
        Instant.fromEpochSeconds(0),
        null,
        AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
    ),
)
private val categories = mapOf(vacationId to vacation)
private val accounts = listOf(cashAmd, cardUsd, depositAmdOffBudget, savingsAmdOffBudget).associateBy { it.id }

private val transferBetweenBudget = OperationDetails.Transfer(cashAmd.id, 100, cardUsd.id, 100, null)
private val transferToOffBudgetWithCategory = OperationDetails.Transfer(cashAmd.id, 100, depositAmdOffBudget.id, 100, vacationId)
private val transferToOffBudgetNoCategory = OperationDetails.Transfer(cashAmd.id, 100, depositAmdOffBudget.id, 100, null)
private val transferFromOffBudget = OperationDetails.Transfer(depositAmdOffBudget.id, 100, cashAmd.id, 100, null)
private val transferBetweenOffBudget = OperationDetails.Transfer(depositAmdOffBudget.id, 100, savingsAmdOffBudget.id, 100, null)

class AccountTextsTest {

    @Test
    fun `WHEN account is cash EXPECT type and currency`() {
        // Prepare
        val expected = "Наличные · AMD"

        // Do
        val actual = accountSubtitle(cashAmd)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is a foreign currency card EXPECT type and its currency`() {
        // Prepare
        val expected = "Карта · USD"

        // Do
        val actual = accountSubtitle(cardUsd)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is a bank account EXPECT word Счёт and currency`() {
        // Prepare
        val expected = "Счёт · AMD"

        // Do
        val actual = accountSubtitle(cashAmd.copy(type = AccountType.BANK_ACCOUNT))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has terms EXPECT interest rate instead of currency`() {
        // Prepare
        val expected = "Вклад · AMD · 9 %"

        // Do
        val actual = accountSubtitle(depositAmdOffBudget)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has no terms EXPECT currency`() {
        // Prepare
        val expected = "Вклад · AMD"

        // Do
        val actual = accountSubtitle(depositAmdOffBudget.copy(loanTerms = null))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is a loan EXPECT word Кредит and currency`() {
        // Prepare
        val expected = "Кредит · AMD"

        // Do
        val actual = accountSubtitle(cashAmd.copy(type = AccountType.LOAN))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has rate and period EXPECT card subtitle with terms and end date`() {
        // Prepare
        val expected = "9 % годовых · проценты в конце срока · до 1 декабря 2027"

        // Do
        val actual = cardSubtitle(depositAmdOffBudget, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no terms EXPECT card subtitle of type and currency only`() {
        // Prepare
        val expected = "Карта · USD"

        // Do
        val actual = cardSubtitle(cardUsd, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between budget accounts EXPECT meaning of budget accounts`() {
        // Prepare
        val expected = "перевод между бюджетными счетами"

        // Do
        val actual = budgetMeaning(transferBetweenBudget, accounts, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from budget to off-budget account EXPECT expense of the envelope`() {
        // Prepare
        val expected = "расход бюджета из конверта «Отпуск»"

        // Do
        val actual = budgetMeaning(transferToOffBudgetWithCategory, accounts, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from budget to off-budget without category EXPECT spending of free money`() {
        // Prepare
        val expected = "расход бюджета из «Свободных»"

        // Do
        val actual = budgetMeaning(transferToOffBudgetNoCategory, accounts, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan repayment has no category EXPECT no-category envelope`() {
        // Prepare
        val expected = "расход бюджета из конверта «Без категории»"
        val loan = depositAmdOffBudget.copy(type = AccountType.LOAN)

        // Do
        val actual = budgetMeaning(transferToOffBudgetNoCategory, accounts + (loan.id to loan), categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from off-budget to budget account EXPECT income to free money`() {
        // Prepare
        val expected = "приход в «Свободные»"

        // Do
        val actual = budgetMeaning(transferFromOffBudget, accounts, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between off-budget accounts EXPECT plain transfer`() {
        // Prepare
        val expected = "перевод"

        // Do
        val actual = budgetMeaning(transferBetweenOffBudget, accounts, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget account is in foreign currency EXPECT T13 note in main currency sign`() {
        // Prepare
        val expected = "Бюджет считает операции этого счёта в ֏ по курсу на дату операции. " +
            "Остаток по текущему курсу не переоценивается, поэтому сумма в «Свободных» и конвертах " +
            "со временем может отличаться от баланса счёта в ֏."

        // Do
        val actual = t13Note(cardUsd, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget account is in main currency EXPECT no T13 note`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = t13Note(cashAmd, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign currency account is off budget EXPECT no T13 note`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = t13Note(cardUsd.copy(inBudget = false), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency equals account currency EXPECT no T13 note for foreign account`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = t13Note(cardUsd, USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance converted EXPECT approx text with six-per-em space groups and no-break space before sign`() {
        // Prepare
        val expected = "≈ 480\u2006\u2060560\u00A0֏ по курсу на сегодня"

        // Do
        val actual = approxToday(Money(48_056_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converted balance has minor units EXPECT approx text rounded to whole units`() {
        // Prepare
        val expected = "≈ 480\u2006\u2060561\u00A0֏ по курсу на сегодня"

        // Do
        val actual = approxToday(Money(48_056_050, AMD))

        // Check
        assertEquals(expected, actual)
    }

    private fun summary(offBudget: List<AccountItem>, debts: DebtsGroup? = null) = AccountsSummary(
        total = Money(700_000, AMD),
        inBudget = AccountGroup(Money(500_000, AMD), emptyList()),
        offBudget = AccountGroup(Money(200_000, AMD), offBudget),
        hidden = emptyList(),
        missingRates = emptySet(),
        ratesCaption = null,
        debts = debts,
    )

    private val depositRow = AccountItem(depositAmdOffBudget.id, "Накопительный", "Вклад", "savings", Money(200_000, AMD), null, true)

    @Test
    fun `WHEN nothing is off budget EXPECT no capital line`() {
        // Prepare
        val summary = summary(offBudget = emptyList())

        // Do
        val actual = capitalLine(summary)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN there are off budget accounts EXPECT capital with deposits and loans`() {
        // Prepare
        val expected = "Всего со вкладами и кредитами"

        // Do
        val actual = capitalLine(summary(offBudget = listOf(depositRow)))?.substringBefore(" —")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are open debts EXPECT capital with debts`() {
        // Prepare
        val debts = DebtsGroup(Money(5_000, AMD), Money(0, AMD), Money(5_000, AMD), "Арам", "", allSettled = false)
        val expected = "Всего со вкладами, кредитами и долгами"

        // Do
        val actual = capitalLine(summary(offBudget = listOf(depositRow), debts = debts))?.substringBefore(" —")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are open debts EXPECT capital includes their net`() {
        // Prepare
        val debts = DebtsGroup(Money(5_000, AMD), Money(0, AMD), Money(5_000, AMD), "Арам", "", allSettled = false)
        val expected = Money(705_000, AMD)

        // Do
        val actual = summary(offBudget = listOf(depositRow), debts = debts).capital

        // Check
        assertEquals(expected, actual)
    }
}
