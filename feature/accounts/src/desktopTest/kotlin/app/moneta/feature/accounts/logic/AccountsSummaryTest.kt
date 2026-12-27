package app.moneta.feature.accounts.logic

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.Figure
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.debt.DebtBalance
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RateTable
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.EUR
import app.moneta.feature.accounts.USD
import app.moneta.feature.accounts.archivedCashAmd
import app.moneta.feature.accounts.cardUsd
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.depositAmdOffBudget
import app.moneta.core.model.account.AccountGoal
import app.moneta.feature.accounts.today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import kotlin.test.AfterTest
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val balances = mapOf(
    cashAmd.id to Money(500_000, AMD),
    cardUsd.id to Money(10_000, USD),
    depositAmdOffBudget.id to Money(200_000, AMD),
    archivedCashAmd.id to Money(99_900, AMD),
)
private val allAccounts = listOf(cashAmd, cardUsd, depositAmdOffBudget, archivedCashAmd)

private val cashItem = AccountItem(cashAmd.id, "Наличные", "Наличные · AMD", "payments", Money(500_000, AMD), null, false)
private val cardItem = AccountItem(
    cardUsd.id, "Карта USD", "Карта · USD", "credit_card", Money(10_000, USD), Money(4_000_000, AMD), false,
)
private val depositItem = AccountItem(
    depositAmdOffBudget.id, "Накопительный", "Вклад · AMD · 9 %", "savings", Money(200_000, AMD), null, true,
)
private val archivedItem = AccountItem(
    archivedCashAmd.id, "Старый кошелёк", "Наличные · AMD", "payments", Money(99_900, AMD), null, false,
)

private fun payeeOf(n: Long) = PayeeId(Uuid.fromLongs(0, n))
private val aramOwes = DebtPerson(payeeOf(1), "Арам", listOf(DebtBalance(AMD, 50_000, today, 50_000, 0)), today)
private val karenIsOwed = DebtPerson(payeeOf(2), "Карен", listOf(DebtBalance(AMD, -20_000, today, 20_000, 0)), today)
private val lianaOwes = DebtPerson(payeeOf(3), "Лиана", listOf(DebtBalance(AMD, 1_000, today, 1_000, 0)), today)
private val davitOwes = DebtPerson(payeeOf(4), "Давит", listOf(DebtBalance(AMD, 1_000, today, 1_000, 0)), today)
private val eleneOwes = DebtPerson(payeeOf(5), "Элен", listOf(DebtBalance(AMD, 1_000, today, 1_000, 0)), today)
private val settledPerson = DebtPerson(payeeOf(6), "Норайр", listOf(DebtBalance(AMD, 0, null, 0, 0)), today)
private val dollarDebtor = DebtPerson(payeeOf(7), "Сурен", listOf(DebtBalance(USD, 100, today, 100, 0)), today)

/** A started budget month with nothing in envelopes: all of [freeMinor] is «Свободно». */
private fun budgetMonth(freeMinor: Long): BudgetMonth.Active {
    val december = YearMonth(2026, 12)
    val free = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(CategoryId(Uuid.fromLongs(0, 99)), december, Money(freeMinor, AMD))))
    return BudgetMonth.Active(december, AMD, december, free, emptyList(), emptyList())
}

class AccountsSummaryTest {
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val rateRepository = application.koin.get<ExchangeRateRepository>()
    private val converter = application.koin.get<RateConverter>()

    @AfterTest
    fun tearDown() {
        application.close()
    }

    private suspend fun table(source: RateSource, withEuro: Boolean = false): RateTable {
        rateRepository.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), source))
        if (withEuro) rateRepository.upsert(ExchangeRateInput(today, EUR, AMD, FixedDecimal.parse("422"), source))
        return converter.table(setOf(USD, EUR), today)
    }

    @Test
    fun `WHEN rates are known EXPECT groups with converted balances and total in main currency`() = runTest {
        // Prepare
        val rates = table(RateSource.CBA)
        val expected = AccountsSummary(
            total = Money(4_700_000, AMD),
            inBudget = AccountGroup(Money(4_500_000, AMD), listOf(cashItem, cardItem)),
            offBudget = AccountGroup(Money(200_000, AMD), listOf(depositItem)),
            hidden = listOf(archivedItem),
            missingRates = emptySet(),
            ratesCaption = "Курсы ЦБ Армении на 30 ноября · 1 \$ = 400,00 ֏",
        )

        // Do
        val actual = AccountsSummaryBuilder.compute(allAccounts, balances, AMD, rates, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate of a currency is missing EXPECT account out of totals and currency reported`() = runTest {
        // Prepare
        val rates = converter.table(setOf(USD), today)
        val expected = AccountsSummary(
            total = Money(700_000, AMD),
            inBudget = AccountGroup(
                Money(500_000, AMD),
                listOf(cashItem, cardItem.copy(converted = null)),
            ),
            offBudget = AccountGroup(Money(200_000, AMD), listOf(depositItem)),
            hidden = listOf(archivedItem),
            missingRates = setOf(USD),
            ratesCaption = null,
        )

        // Do
        val actual = AccountsSummaryBuilder.compute(allAccounts, balances, AMD, rates, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates come from several currencies EXPECT caption with each rate`() = runTest {
        // Prepare
        val rates = table(RateSource.CBA, withEuro = true)
        val euroAccount = cardUsd.copy(id = cashAmd.id, currency = EUR)
        val expected = "Курсы ЦБ Армении на 30 ноября · 1 € = 422,00 ֏ · 1 \$ = 400,00 ֏"

        // Do
        val actual = AccountsSummaryBuilder.compute(
            listOf(euroAccount, cardUsd),
            mapOf(euroAccount.id to Money(100, EUR), cardUsd.id to Money(100, USD)),
            AMD,
            rates,
            today,
        ).ratesCaption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rate is not from the central bank EXPECT caption without source name`() = runTest {
        // Prepare
        val rates = table(RateSource.MANUAL)
        val expected = "Курсы на 30 ноября · 1 \$ = 400,00 ֏"

        // Do
        val actual = AccountsSummaryBuilder.compute(listOf(cardUsd), balances, AMD, rates, today).ratesCaption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only main currency accounts EXPECT no rates caption`() = runTest {
        // Prepare
        val rates = converter.table(setOf(USD), today)
        val expected: String? = null

        // Do
        val actual = AccountsSummaryBuilder.compute(listOf(cashAmd), balances, AMD, rates, today).ratesCaption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN people owe both ways EXPECT debts group with sums, net and names`() = runTest {
        // Prepare
        val rates = converter.table(emptySet(), today)
        val expected = DebtsGroup(
            Money(50_000, AMD), Money(20_000, AMD), Money(30_000, AMD), "Арам", "Карен", false,
            listOf(
                DebtItem(payeeOf(1), "Арам", Money(50_000, AMD), null),
                DebtItem(payeeOf(2), "Карен", Money(-20_000, AMD), null),
            ),
        )

        // Do
        val actual = AccountsSummaryBuilder.compute(listOf(cashAmd), balances, AMD, rates, today, listOf(aramOwes, karenIsOwed)).debts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than three people owe EXPECT first three names and the rest counted`() = runTest {
        // Prepare
        val rates = converter.table(emptySet(), today)
        val expected = "Арам, Лиана, Давит и ещё 1"

        // Do
        val actual = AccountsSummaryBuilder.compute(
            listOf(cashAmd), balances, AMD, rates, today, listOf(aramOwes, lianaOwes, davitOwes, eleneOwes),
        ).debts?.namesOwedToMe

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every person is settled EXPECT debts group marked all settled`() = runTest {
        // Prepare
        val rates = converter.table(emptySet(), today)
        val expected = DebtsGroup(Money(0, AMD), Money(0, AMD), Money(0, AMD), "", "", true, listOf(DebtItem(payeeOf(6), "Норайр", Money(0, AMD), null)))

        // Do
        val actual = AccountsSummaryBuilder.compute(listOf(cashAmd), balances, AMD, rates, today, listOf(settledPerson)).debts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no debt operations exist EXPECT no debts group`() = runTest {
        // Prepare
        val rates = converter.table(emptySet(), today)
        val expected: DebtsGroup? = null

        // Do
        val actual = AccountsSummaryBuilder.compute(listOf(cashAmd), balances, AMD, rates, today).debts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt currency has no rate EXPECT it out of sums and currency reported`() = runTest {
        // Prepare
        val rates = converter.table(setOf(USD), today)
        val expected = DebtsGroup(
            Money(0, AMD), Money(0, AMD), Money(0, AMD), "Сурен", "", false,
            listOf(DebtItem(payeeOf(7), "Сурен", Money(100, USD), null)),
        ) to setOf(USD)

        // Do
        val summary = AccountsSummaryBuilder.compute(emptyList(), emptyMap(), AMD, rates, today, listOf(dollarDebtor))
        val actual = summary.debts to summary.missingRates

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt currency has a rate EXPECT it converted to main currency`() = runTest {
        // Prepare
        val rates = table(RateSource.CBA)
        val expected = Money(40_000, AMD)

        // Do
        val actual = AccountsSummaryBuilder.compute(emptyList(), emptyMap(), AMD, rates, today, listOf(dollarDebtor)).debts?.owedToMe

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user owes in another currency EXPECT the item signed in both currencies`() = runTest {
        // Prepare
        val rates = table(RateSource.CBA)
        val owedDollars = DebtPerson(payeeOf(8), "Ани", listOf(DebtBalance(USD, -100, today, 100, 0)), today)
        val expected = listOf(DebtItem(payeeOf(8), "Ани", Money(-100, USD), Money(-40_000, AMD)))

        // Do
        val actual = AccountsSummaryBuilder.compute(emptyList(), emptyMap(), AMD, rates, today, listOf(owedDollars)).debts?.items

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has a goal EXPECT strip with percent of the goal and amount without currency`() = runTest {
        // Prepare
        val withGoal = depositAmdOffBudget.copy(goal = AccountGoal(300_000, null))
        val expected = GoalStripUi(0.67f, "67\u00A0% из 3\u2006\u2060000")

        // Do
        val summary = AccountsSummaryBuilder.compute(listOf(withGoal), balances, AMD, converter.table(setOf(USD), today), today)
        val actual = summary.offBudget.items.single().goal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a hidden account is in budget EXPECT its money in the budget equation without a gap`() = runTest {
        // Prepare
        val rates = converter.table(setOf(USD), today)

        // Do
        val actual = AccountsSummaryBuilder.compute(
            listOf(cashAmd, archivedCashAmd), balances, AMD, rates, today, budgetMonth = budgetMonth(599_900),
        ).budget?.gap

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN a budget account has no rate EXPECT budget equation without a gap`() = runTest {
        // Prepare
        val rates = converter.table(setOf(USD), today)

        // Do
        val actual = AccountsSummaryBuilder.compute(
            listOf(cashAmd, cardUsd), balances, AMD, rates, today, budgetMonth = budgetMonth(100_000),
        ).budget?.gap

        // Check
        assertNull(actual)
    }
}
