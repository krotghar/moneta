package app.moneytracker.feature.accounts.logic

import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.feature.accounts.AMD
import app.moneytracker.feature.accounts.USD
import app.moneytracker.feature.accounts.cardUsd
import app.moneytracker.feature.accounts.cashAmd
import app.moneytracker.feature.accounts.depositAmdOffBudget
import app.moneytracker.feature.accounts.savingsAmdOffBudget
import kotlin.test.Test
import kotlin.test.assertEquals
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
        val expected = "Вклад · 9 %"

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
    fun `WHEN deposit has rate and period EXPECT card subtitle with end month`() {
        // Prepare
        val expected = "Вклад · AMD · 9 % годовых · до декабря 2027"

        // Do
        val actual = cardSubtitle(depositAmdOffBudget)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no terms EXPECT card subtitle of type and currency only`() {
        // Prepare
        val expected = "Карта · USD"

        // Do
        val actual = cardSubtitle(cardUsd)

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
    fun `WHEN transfer from budget to off-budget without category EXPECT no-category envelope`() {
        // Prepare
        val expected = "расход бюджета из конверта «Без категории»"

        // Do
        val actual = budgetMeaning(transferToOffBudgetNoCategory, accounts, categories)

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
    fun `WHEN balance converted EXPECT approx text with thin space groups and no-break space before sign`() {
        // Prepare
        val expected = "≈ 480\u2009\u2060560\u00A0֏ по курсу на сегодня"

        // Do
        val actual = approxToday(Money(48_056_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converted balance has minor units EXPECT approx text rounded to whole units`() {
        // Prepare
        val expected = "≈ 480\u2009\u2060561\u00A0֏ по курсу на сегодня"

        // Do
        val actual = approxToday(Money(48_056_050, AMD))

        // Check
        assertEquals(expected, actual)
    }
}
