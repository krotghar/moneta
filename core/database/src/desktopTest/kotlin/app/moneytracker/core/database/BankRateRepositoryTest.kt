package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.repository.SqlBankRateRepository
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Instant

private val USD = CurrencyCode("USD")
private val GEL = CurrencyCode("GEL")
private val morning = Instant.fromEpochMilliseconds(1_796_100_000_000)
private val evening = Instant.fromEpochMilliseconds(1_796_140_000_000)
private val nov30 = LocalDate(2026, 11, 30)
private val dec1 = LocalDate(2026, 12, 1)
private val dec3 = LocalDate(2026, 12, 3)

private val acbaCardUsd = BankRate(
    dec1, Bank.ACBA, BankRateType.CARD, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362.5"), morning,
)
private val acbaNonCashGel = BankRate(
    dec1, Bank.ACBA, BankRateType.NONCASH, GEL, FixedDecimal.parse("136"), null, morning,
)
private val acbaCardUsdEvening = acbaCardUsd.copy(sell = FixedDecimal.parse("363"), fetchedAt = evening)
private val ardshinNonCashUsd = BankRate(
    dec1, Bank.ARDSHINBANK, BankRateType.NONCASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362.5"), morning,
)
private val acbaCardUsdNov30 = acbaCardUsd.copy(date = nov30)
private val rateWithoutSides = acbaCardUsd.copy(buy = null, sell = null)

class BankRateRepositoryTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), MoneyTrackerDatabase.Schema)
    private val database = MoneyTrackerDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val repository = SqlBankRateRepository(database, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN snapshot saved EXPECT rates of the bank read back`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(acbaCardUsd, acbaNonCashGel)

        // Do
        repository.saveSnapshot(dec1, listOf(acbaNonCashGel, acbaCardUsd, ardshinNonCashUsd))
        val actual = repository.snapshot(Bank.ACBA, dec1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same day saved again EXPECT snapshot of the bank replaced and other banks kept`() = runTest(dispatcher) {
        // Prepare
        repository.saveSnapshot(dec1, listOf(acbaCardUsd, acbaNonCashGel, ardshinNonCashUsd))
        val expected = listOf(acbaCardUsdEvening) to listOf(ardshinNonCashUsd)

        // Do
        repository.saveSnapshot(dec1, listOf(acbaCardUsdEvening))
        val actual = repository.snapshot(Bank.ACBA, dec1) to repository.snapshot(Bank.ARDSHINBANK, dec1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN latest snapshot date asked EXPECT latest date of the bank within range`() = runTest(dispatcher) {
        // Prepare
        repository.saveSnapshot(nov30, listOf(acbaCardUsdNov30))
        repository.saveSnapshot(dec1, listOf(acbaCardUsd))
        repository.saveSnapshot(dec3, listOf(ardshinNonCashUsd.copy(date = dec3)))
        val expected = listOf(dec1, nov30, null)

        // Do
        val actual = listOf(
            repository.latestSnapshotDate(Bank.ACBA, nov30, dec3),
            repository.latestSnapshotDate(Bank.ACBA, nov30, nov30),
            repository.latestSnapshotDate(Bank.INECOBANK, nov30, dec3),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate of another date saved in snapshot EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare
        val rates = listOf(acbaCardUsdNov30)

        // Do
        val action: suspend () -> Unit = { repository.saveSnapshot(dec1, rates) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN rate without buy and sell saved EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare
        val rates = listOf(rateWithoutSides)

        // Do
        val action: suspend () -> Unit = { repository.saveSnapshot(dec1, rates) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }
}
