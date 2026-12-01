package app.moneytracker.feature.currency

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.feature.currency.rates.RefreshStatus
import app.moneytracker.feature.currency.ui.StatusText
import app.moneytracker.feature.currency.ui.formatDate
import app.moneytracker.feature.currency.ui.formatRate
import app.moneytracker.feature.currency.ui.formatRateInput
import app.moneytracker.feature.currency.ui.refreshStatusText
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val today = LocalDate(2030, 5, 20)
private val USD = CurrencyCode("USD")
private val GEL = CurrencyCode("GEL")
private val KZT = CurrencyCode("KZT")

class RateTextTest {

    @Test
    fun `WHEN rates formatted EXPECT grouping comma at least two decimals and rounding by magnitude`() {
        // Prepare
        val expected = listOf("400,50", "1\u2009\u2060284,13", "401,12", "2,5678", "2,57", "0,0001845", "0,01235", "401,00")

        // Do
        val actual = listOf(
            formatRate(FixedDecimal.parse("400.5")),
            formatRate(FixedDecimal.parse("1284.125")),
            formatRate(FixedDecimal.parse("401.1234567890")),
            formatRate(FixedDecimal.parse("2.56781")),
            formatRate(FixedDecimal.parse("2.57")),
            formatRate(FixedDecimal.parse("0.00018451")),
            formatRate(FixedDecimal.parse("0.012345")),
            formatRate(FixedDecimal.parse("401")),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate prepared for input EXPECT rounded value without grouping and trailing zeros`() {
        // Prepare
        val expected = listOf("401,5", "1284,13", "401", "2,5678")

        // Do
        val actual = listOf(
            formatRateInput(FixedDecimal.parse("401.5")),
            formatRateInput(FixedDecimal.parse("1284.125")),
            formatRateInput(FixedDecimal.parse("401")),
            formatRateInput(FixedDecimal.parse("2.5678")),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dates formatted EXPECT year only outside current year`() {
        // Prepare
        val expected = listOf("17 мая", "31 декабря 2029")

        // Do
        val actual = listOf(formatDate(LocalDate(2030, 5, 17), today), formatDate(LocalDate(2029, 12, 31), today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refresh fell back to market and missed a currency EXPECT all parts listed and marked as error`() {
        // Prepare
        val status = RefreshStatus.Finished(
            RefreshResult.Updated(LocalDate(2030, 5, 17), setOf(USD), setOf(GEL), setOf(KZT), RuntimeException()),
        )
        val expected = StatusText(
            "Официальный курс на 17 мая · ЦБ Армении не ответил · рыночный: GEL · нет курса: KZT",
            isError = true,
        )

        // Do
        val actual = refreshStatusText(status, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refresh failed EXPECT error status text`() {
        // Prepare
        val expected = StatusText("Не удалось загрузить курсы. Проверьте интернет и повторите", isError = true)

        // Do
        val actual = refreshStatusText(RefreshStatus.Finished(RefreshResult.Failed(RuntimeException())), today)

        // Check
        assertEquals(expected, actual)
    }
}
