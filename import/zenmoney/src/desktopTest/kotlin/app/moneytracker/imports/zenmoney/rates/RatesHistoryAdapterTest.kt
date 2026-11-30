package app.moneytracker.imports.zenmoney.rates

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.FailedRange
import app.moneytracker.core.rates.HistoryProgress
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.RatesHistoryLoader
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val RUB = CurrencyCode("RUB")
private val from = LocalDate(2024, 1, 1)
private val to = LocalDate(2026, 11, 30)

private val loadedResult = HistoryResult(written = 10, withoutRates = setOf(EUR), failed = emptyList(), notCoveredBefore = null)
private val failedResult = HistoryResult(
    written = 3,
    withoutRates = emptySet(),
    failed = listOf(FailedRange(from, to, IllegalStateException("synthetic"))),
    notCoveredBefore = null,
)

class RatesHistoryAdapterTest {
    private var result = loadedResult
    private val requests = mutableListOf<Triple<Set<CurrencyCode>, LocalDate, LocalDate>>()
    private val fake = object : RatesHistoryLoader {
        override suspend fun load(
            currencies: Set<CurrencyCode>,
            from: LocalDate,
            to: LocalDate,
            onProgress: (HistoryProgress) -> Unit,
        ): HistoryResult {
            requests += Triple(currencies, from, to)
            return result
        }
    }
    private val adapter = RatesHistoryAdapter(fake)

    @Test
    fun `WHEN all ranges loaded EXPECT loaded result`() = runTest {
        // Prepare
        val expected = RatesLoadResult.Loaded

        // Do
        val actual = adapter.loadHistory(setOf(USD), RUB, from, to)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN some range failed EXPECT unavailable result`() = runTest {
        // Prepare
        result = failedResult
        val expected = RatesLoadResult.Unavailable

        // Do
        val actual = adapter.loadHistory(setOf(USD), RUB, from, to)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history requested EXPECT account currencies with the quote and same dates passed on`() = runTest {
        // Prepare
        val expected = listOf(Triple(setOf(USD, EUR, RUB), from, to))

        // Do
        adapter.loadHistory(setOf(USD, EUR), RUB, from, to)
        val actual = requests.toList()

        // Check
        assertEquals(expected, actual)
    }
}
