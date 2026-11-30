package app.moneytracker.feature.accounts.logic

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RateTable
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.accounts.AMD
import app.moneytracker.feature.accounts.EUR
import app.moneytracker.feature.accounts.USD
import app.moneytracker.feature.accounts.archivedCashAmd
import app.moneytracker.feature.accounts.cardUsd
import app.moneytracker.feature.accounts.cashAmd
import app.moneytracker.feature.accounts.depositAmdOffBudget
import app.moneytracker.feature.accounts.today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.koin.dsl.koinApplication
import kotlin.test.AfterTest
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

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
    depositAmdOffBudget.id, "Накопительный", "Вклад · 9 %", "savings", Money(200_000, AMD), null, true,
)
private val archivedItem = AccountItem(
    archivedCashAmd.id, "Старый кошелёк", "Наличные · AMD", "payments", Money(99_900, AMD), null, false,
)

class AccountsSummaryTest {
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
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
}
