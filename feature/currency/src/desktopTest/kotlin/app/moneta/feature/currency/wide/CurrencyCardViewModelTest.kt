package app.moneta.feature.currency.wide

import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.FailedRange
import app.moneta.core.rates.HistoryResult
import app.moneta.core.rates.ManualRates
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val monday = LocalDate(2030, 5, 20)
private val friday = LocalDate(2030, 5, 17)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.NIL))
private val days = TodaySource { flowOf(monday) }

private fun rate(date: LocalDate, value: String, source: RateSource) = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, date.toEpochDays())), date, USD, AMD, FixedDecimal.parse(value), source, meta,
)

// More digits than the field shows: written back from the field, it would be another rate.
private val mondayRate = rate(monday, "390.1234", RateSource.CBA)
private val fridayRate = rate(friday, "388.7654", RateSource.CBA)
private val mondayManual = rate(monday, "395.5678", RateSource.MANUAL)

private val offline = HistoryResult(0, emptySet(), listOf(FailedRange(monday, monday, IllegalStateException("offline"))), null)

private class StoredRates(vararg initial: ExchangeRate) : ExchangeRateRepository, ManualRates {
    val all = MutableStateFlow(initial.toList())
    val written = mutableListOf<Pair<LocalDate, String>>()

    /** What the download after a removal answers, once [download] lets it. */
    var reload: HistoryResult? = null
    var download: CompletableDeferred<Unit>? = null
    var crash: Throwable? = null

    override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>> =
        all.map { rates -> rates.filter { it.date in from..to }.sortedBy { it.date } }

    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> = error("not used")
    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = error("not used")
    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> = error("not used")
    override suspend fun delete(id: ExchangeRateId) = error("not used")

    override suspend fun set(currency: CurrencyCode, date: LocalDate, perUnit: FixedDecimal): ExchangeRateId {
        crash?.let { throw it }
        written += date to perUnit.toString()
        val row = rate(date, "1", RateSource.MANUAL).copy(rate = perUnit)
        all.value = all.value.filter { it.date != date } + row
        return row.id
    }

    override suspend fun clear(currency: CurrencyCode, date: LocalDate): HistoryResult? {
        all.value = all.value.filterNot { it.date == date && it.source == RateSource.MANUAL }
        download?.await()
        crash?.let { throw it }
        return reload
    }

    fun on(date: LocalDate): String? = all.value.firstOrNull { it.date == date }?.let { "${it.source} ${it.rate}" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CurrencyCardViewModelTest {

    private val undo = UndoHistory()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun model(rates: StoredRates) = CurrencyCardViewModel(USD, rates, rates, undo, days)

    private fun CurrencyCardViewModel.save() = save({}, {})

    @Test
    fun `WHEN the shown rate is typed back and another day is saved EXPECT nothing written`() {
        // Prepare
        val rates = StoredRates(fridayRate, mondayRate)
        val model = model(rates)
        val expected = emptyList<Pair<LocalDate, String>>()

        // Do
        model.onRate("390,125")
        model.onRate("390,12")
        model.pick(friday)
        model.save()
        val actual = rates.written

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another day is picked over a typed rate EXPECT that day's rate shown and nothing written`() {
        // Prepare
        val rates = StoredRates(fridayRate, mondayRate)
        val model = model(rates)
        val expected = "388,77" to emptyList<Pair<LocalDate, String>>()

        // Do
        model.onRate("401")
        model.pick(friday)
        val shown = model.state.value.input
        model.save()
        val actual = shown to rates.written

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card is closed while the official rate downloads EXPECT the removed rate to be taken back`() = runTest {
        // Prepare
        val rates = StoredRates(mondayManual)
        rates.download = CompletableDeferred()
        val model = model(rates)
        val expected = "MANUAL 395.5678"

        // Do
        model.clear()
        model.viewModelScope.cancel()
        undo.undoLast()
        val actual = rates.on(monday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rate is typed for another day while the official one downloads EXPECT it kept`() {
        // Prepare
        val rates = StoredRates(fridayRate, mondayManual)
        val download = CompletableDeferred<Unit>()
        rates.download = download
        val model = model(rates)
        val expected = "401"

        // Do
        model.clear()
        model.pick(friday)
        model.onRate("401")
        download.complete(Unit)
        val actual = model.state.value.input

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the download fails with an error EXPECT the removed rate to be taken back`() = runTest {
        // Prepare
        val rates = StoredRates(mondayManual)
        rates.crash = Error("database")
        val model = model(rates)
        rates.download = CompletableDeferred<Unit>().also { it.complete(Unit) }
        val expected = "Курс изменён"

        // Do
        model.clear()
        val actual = undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has changed the rate since EXPECT the undo refused with the reason`() = runTest {
        // Prepare
        val rates = StoredRates(mondayRate)
        val model = model(rates)
        model.onRate("401")
        model.save()
        rates.all.value = listOf(rate(monday, "402.5", RateSource.MANUAL))
        val expected = "Не вернуть: курс с тех пор изменили" to "MANUAL 402.5"

        // Do
        undo.undoLast()
        val actual = undo.notice.value?.text to rates.on(monday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the official rate does not come back EXPECT the undo to say so and no manual rate`() = runTest {
        // Prepare
        val rates = StoredRates(mondayRate)
        rates.reload = offline
        val model = model(rates)
        model.onRate("401")
        model.save()
        val expected = Triple(
            "Ручной курс убран, но официальный не загрузился. Он подтянется при следующем обновлении",
            false,
            null,
        )

        // Do
        undo.undoLast()
        val notice = undo.notice.value
        val actual = Triple(notice?.text, notice?.canUndo, rates.on(monday))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails with an error EXPECT one answer that it failed`() {
        // Prepare
        val rates = StoredRates(mondayRate)
        rates.crash = Error("database")
        val model = model(rates)
        model.onRate("401")
        val answers = mutableListOf<String>()
        val expected = listOf("failed null")

        // Do
        model.save({ answers += "saved" }, { answers += "failed $it" })
        val actual = answers

        // Check
        assertEquals(expected, actual)
    }
}
