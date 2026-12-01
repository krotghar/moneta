package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.BankRatesRefresher
import app.moneytracker.core.rates.BankRefreshResult
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.RefreshResult
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val officialUpdated = RefreshResult.Updated(
    officialDate = LocalDate(2026, 11, 30),
    official = setOf(CurrencyCode("USD")),
    market = emptySet(),
    missing = emptySet(),
    officialError = null,
)

private class RecordingRates : RatesRefresher {
    val calls = mutableListOf<String>()

    override suspend fun refresh(): RefreshResult {
        calls += "rates.refresh"
        return officialUpdated
    }

    override suspend fun refreshIfStale(): RefreshResult {
        calls += "rates.refreshIfStale"
        return officialUpdated
    }
}

private class FailingBankRates(private val calls: MutableList<String>) : BankRatesRefresher {
    override suspend fun refresh(): BankRefreshResult {
        calls += "banks.refresh"
        throw IllegalStateException("bank refresh broke")
    }

    override suspend fun refreshIfStale(): BankRefreshResult {
        calls += "banks.refreshIfStale"
        throw IllegalStateException("bank refresh broke")
    }
}

class DailyRatesRefresherTest {

    @Test
    fun `WHEN daily refresh runs and banks fail EXPECT official result and both refreshed`() = runTest {
        // Prepare
        val rates = RecordingRates()
        val refresher = DailyRatesRefresher(rates, FailingBankRates(rates.calls))
        val expected: Pair<RefreshResult, List<String>> =
            officialUpdated to listOf("rates.refreshIfStale", "banks.refreshIfStale")

        // Do
        val actual: Pair<RefreshResult, List<String>> = refresher.refreshIfStale() to rates.calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual refresh runs EXPECT official result without waiting for banks`() = runTest {
        // Prepare
        val rates = RecordingRates()
        val refresher = DailyRatesRefresher(rates, FailingBankRates(rates.calls))
        val expected: Pair<RefreshResult, List<String>> = officialUpdated to listOf("rates.refresh")

        // Do
        val actual: Pair<RefreshResult, List<String>> = refresher.refresh() to rates.calls

        // Check
        assertEquals(expected, actual)
    }
}
