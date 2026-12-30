package app.moneta.feature.currency.ios

import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.RefreshResult
import app.moneta.feature.currency.rates.CurrencyRateRow
import app.moneta.feature.currency.rates.CurrencyRatesState
import app.moneta.feature.currency.rates.RefreshStatus
import app.moneta.feature.currency.wide.CurrencyCardState
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val today = LocalDate(2026, 12, 24)
private val USD = CurrencyCode("USD")
private val GEL = CurrencyCode("GEL")
private val EUR = CurrencyCode("EUR")
private val written = Instant.fromEpochMilliseconds(0)

private fun rate(currency: CurrencyCode, day: LocalDate, value: String, source: RateSource = RateSource.CBA) =
    ExchangeRate(ExchangeRateId(Uuid.random()), day, currency, CurrencyCode("AMD"), FixedDecimal.parse(value), source, RecordMeta(written, written, null, AuthorId(Uuid.random())))

/** A narrow no-break space of the amounts is not what is checked here. */
private fun lines(items: List<RateItem>) = items.mapNotNull { item ->
    when (item) {
        is RateItem.Problem -> "! ${item.text}"
        is RateItem.Title -> "# ${item.title}, ${item.note}"
        is RateItem.Rate -> "${item.currency.value} ${item.rate} ${item.source}"
        is RateItem.Hero -> "= ${item.caption} ${item.rate}"
        is RateItem.Chart -> item.spoken
        is RateItem.Day -> "${item.title} ${item.rate} ${item.source}"
        is RateItem.Empty -> item.title
        RateItem.End -> null
    }?.replace('\u00a0', ' ')
}

class RateItemsTest {

    @Test
    fun `WHEN the rates are of different days EXPECT the title to say the newest and a row its own`() {
        // Prepare
        val rows = listOf(
            CurrencyRateRow(EUR, null),
            CurrencyRateRow(GEL, rate(GEL, LocalDate(2026, 12, 20), "143.2", RateSource.MARKET)),
            CurrencyRateRow(USD, rate(USD, today, "390.5", RateSource.MANUAL)),
        )
        val expected = listOf("# К драму, сегодня", "EUR — курса ещё нет", "GEL 143,20 ֏ рыночный · 20 декабря", "USD 390,50 ֏ изменён вручную")

        // Do
        val actual = lines(rateItems(CurrencyRatesState(rows, RefreshStatus.Idle, today)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the refresh has failed EXPECT the reason first and the day of the old rates`() {
        // Prepare
        val state = CurrencyRatesState(
            listOf(CurrencyRateRow(USD, rate(USD, LocalDate(2026, 12, 22), "390.5"))), RefreshStatus.Finished(RefreshResult.Failed(Exception())), today,
        )
        val expected = listOf("! Не удалось загрузить курсы. Проверьте интернет и повторите", "# К драму, на 22 декабря", "USD 390,50 ֏ ЦБ Армении")

        // Do
        val actual = lines(rateItems(state))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is read yet EXPECT an empty screen and not the words that there is nothing`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        val actual = lines(rateItems(CurrencyRatesState(emptyList(), RefreshStatus.Idle, today, loaded = false)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the history is shown EXPECT the newest rate then the ends of the year then the days`() {
        // Prepare
        val rates = listOf(rate(USD, today, "390.5"), rate(USD, LocalDate(2026, 12, 23), "395"), rate(USD, LocalDate(2025, 12, 30), "380.25"))
        val expected = listOf(
            "= сегодня, 24 декабря 390,50 ֏",
            "График. Самый низкий 380,25, 30 декабря 2025. Самый высокий 395,00, 23 декабря",
            "# По дням, null",
            "Сегодня, 24 декабря 390,50 ֏ ЦБ Армении",
            "Вчера, 23 декабря 395,00 ֏ ЦБ Армении",
            "30 декабря 2025, вторник 380,25 ֏ ЦБ Армении",
        )

        // Do
        val actual = lines(historyItems(CurrencyCardState(USD, today, rates)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the scale is built EXPECT round marks around the rates and enough decimals to tell them apart`() {
        // Prepare
        val expected = listOf(
            listOf("380", "385", "390", "395"),
            listOf("0,000170", "0,000175", "0,000180", "0,000185", "0,000190"),
            listOf("396", "398", "400", "402", "404"),
        )

        // Do
        val actual = listOf(RateScale(380.25, 395.0), RateScale(0.000171, 0.00019), RateScale(400.0, 400.0)).map { scale -> scale.marks.map(scale::label) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the history is short EXPECT days under the line instead of months`() {
        // Prepare
        val expected = listOf("дек", "июн", "дек") to listOf("1 дек", "24 дек")

        // Do
        val actual = chartMonths(LocalDate(2025, 12, 24), today).map { it.second } to chartMonths(LocalDate(2026, 12, 1), today).map { it.second }

        // Check
        assertEquals(expected, actual)
    }
}
