package app.moneta.sync.client

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.ServerRatesWriter
import app.moneta.core.rates.di.ratesModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val firstDay = LocalDate(2020, 1, 1)
private val manualDay = LocalDate(2020, 3, 3)
private val rates = (0 until 1200).map { ServerOfficialRate(firstDay.plus(it, DateTimeUnit.DAY), USD, FixedDecimal.parse("390"), market = false) }

/** Rates from the server written into a real database. */
class RatesBatchWriteTest {
    private val client = TestClient("rates", System.currentTimeMillis()).also { it.koin.loadModules(listOf(ratesModule)) }
    private val repository = client.get<ExchangeRateRepository>()
    private val writer = client.get<ServerRatesWriter>()
    private val flows = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun tearDown() {
        flows.cancel()
        client.close()
    }

    private fun allRates() = repository.observeRates(USD, AMD, firstDay, rates.last().date)

    private fun changeLog() = client.database.changeLogQueries.selectAll().executeAsList()

    @Test
    fun `WHEN server sends 1200 rates EXPECT an observer notified at most once per batch`() = runBlocking {
        // Prepare
        val sizes = CopyOnWriteArrayList<Int>()
        flows.launch { allRates().collect { sizes += it.size } }
        withTimeout(20_000) { while (sizes.isEmpty()) delay(10) }

        // Do
        writer.writeOfficial(rates)
        withTimeout(60_000) { while (sizes.last() != rates.size) delay(10) }
        val actual = sizes.size <= 4

        // Check
        val expected = true
        assertEquals(expected, actual, "emissions: ${sizes.size}")
    }

    @Test
    fun `WHEN server sends the same rates again EXPECT nothing added to the change log`() = runBlocking {
        // Prepare
        writer.writeOfficial(rates)
        val expected = changeLog()

        // Do
        writer.writeOfficial(rates)
        val actual = changeLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server sends a rate for a manually set day EXPECT the manual rate kept and not logged again`() = runBlocking {
        // Prepare
        val manualId = repository.upsert(ExchangeRateInput(manualDay, USD, AMD, FixedDecimal.parse("400"), RateSource.MANUAL))

        // Do
        writer.writeOfficial(rates)
        val stored = allRates().first().single { it.date == manualDay }
        val actual = Triple(stored.rate, stored.source, changeLog().count { it.entity_id == manualId.value.toString() })

        // Check
        val expected = Triple(FixedDecimal.parse("400"), RateSource.MANUAL, 1)
        assertEquals(expected, actual)
    }
}
