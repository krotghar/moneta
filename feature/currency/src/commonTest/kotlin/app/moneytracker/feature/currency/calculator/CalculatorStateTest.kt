package app.moneytracker.feature.currency.calculator

import app.moneytracker.core.designsystem.component.CalcKey
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val KZT = CurrencyCode("KZT")
private val today = LocalDate(2030, 5, 20)
private val yesterday = LocalDate(2030, 5, 19)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.NIL))

private fun official(id: Long, currency: CurrencyCode, value: String, source: RateSource = RateSource.CBA) =
    ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, id)), today, currency, AMD, FixedDecimal.parse(value), source, meta)

private val rates: Map<CurrencyCode, ExchangeRate?> = mapOf(
    USD to official(1, USD, "387.5"),
    KZT to official(2, KZT, "0.8", RateSource.MARKET),
)
private val oneHundred = listOf(CalcKey.Digit(1), CalcKey.Digit(0), CalcKey.Digit(0)).fold(CalcExpression()) { acc, key -> acc.press(key) }
private val noneTyped = CalcExpression()

private val ardshinNoncash = BankQuotes(Bank.ARDSHINBANK, BankRateType.NONCASH, yesterday, mapOf(USD to FixedDecimal.parse("391")))
private val idbankCard = BankQuotes(Bank.IDBANK, BankRateType.CARD, today, mapOf(USD to FixedDecimal.parse("392")))

class CalculatorStateTest {

    @Test
    fun `WHEN the official source EXPECT rows by official rates with market mark and without bank suffix`() {
        // Prepare
        val expected = listOf("1\u00A0\$ = 387,50\u00A0֏", "1\u00A0\$ = 484,38\u00A0₸ · рыночный")

        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today).rows.map { it.sub }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank quotes the source currency EXPECT drams row by its sell rate`() {
        // Prepare
        val expected = "39\u2009\u2060100\u00A0֏"

        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today, ardshinNoncash, CalcRateSource.Bank(Bank.ARDSHINBANK))
            .rows.single { it.currency == AMD }.amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank does not quote a currency EXPECT official suffix on its row`() {
        // Prepare
        val expected = "1\u00A0\$ = 488,75\u00A0₸ · ЦБ · рыночный"

        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today, ardshinNoncash, CalcRateSource.Bank(Bank.ARDSHINBANK))
            .rows.single { it.currency == KZT }.sub

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank quotes both currencies of a row EXPECT no official suffix`() {
        // Prepare
        val expected = "1\u00A0\$ = 391,00\u00A0֏"

        // Do
        val actual = buildCalculatorState(rates, noneTyped, USD, today, ardshinNoncash, CalcRateSource.Bank(Bank.ARDSHINBANK))
            .rows.single { it.currency == AMD }.sub

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source is a non-cash bank rate EXPECT caption with non-cash sell and its day`() {
        // Prepare
        val expected = "безналичный, продажа · 19 мая"

        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today, ardshinNoncash, CalcRateSource.Bank(Bank.ARDSHINBANK)).sourceCaption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source is a card bank rate from rate am EXPECT card caption and the rate am link`() {
        // Prepare
        val expected = Triple("карточный, продажа · 20 мая", true, "IDBank")

        // Do
        val state = buildCalculatorState(rates, oneHundred, USD, today, idbankCard, CalcRateSource.Bank(Bank.IDBANK))
        val actual = Triple(state.sourceCaption, state.rateAm, state.sourceName)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quotes belong to another bank than the chosen one EXPECT official rows and no bank rate caption`() {
        // Prepare
        val expected = Pair("курса банка ещё нет — по ЦБ", "1\u00A0\$ = 387,50\u00A0֏")

        // Do
        val state = buildCalculatorState(rates, noneTyped, USD, today, ardshinNoncash, CalcRateSource.Bank(Bank.IDBANK))
        val actual = Pair(state.sourceCaption, state.rows.single { it.currency == AMD }.sub)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source is Ardshinbank EXPECT no rate am link`() {
        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today, ardshinNoncash, CalcRateSource.Bank(Bank.ARDSHINBANK)).rateAm

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN bank has no snapshot EXPECT the official rows and the no bank rate caption`() {
        // Prepare
        val expected = "курса банка ещё нет — по ЦБ"

        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today, null, CalcRateSource.Bank(Bank.IDBANK)).sourceCaption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source is the official one EXPECT caption with the day of the latest rate`() {
        // Prepare
        val expected = "официальный на 20 мая"

        // Do
        val actual = buildCalculatorState(rates, oneHundred, USD, today).sourceCaption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN snapshot has card and non-cash rows EXPECT card quotes`() {
        // Prepare
        val fetched = Instant.fromEpochMilliseconds(0)
        val snapshot = listOf(
            BankRate(today, Bank.IDBANK, BankRateType.NONCASH, USD, null, FixedDecimal.parse("390"), fetched),
            BankRate(today, Bank.IDBANK, BankRateType.CARD, USD, null, FixedDecimal.parse("392"), fetched),
        )
        val expected = BankQuotes(Bank.IDBANK, BankRateType.CARD, today, mapOf(USD to FixedDecimal.parse("392")))

        // Do
        val actual = bankQuotes(Bank.IDBANK, today, snapshot)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN snapshot has only non-cash sell rows EXPECT non-cash quotes`() {
        // Prepare
        val fetched = Instant.fromEpochMilliseconds(0)
        val snapshot = listOf(
            BankRate(today, Bank.ARDSHINBANK, BankRateType.NONCASH, USD, null, FixedDecimal.parse("391"), fetched),
            BankRate(today, Bank.ARDSHINBANK, BankRateType.CASH, USD, null, FixedDecimal.parse("395"), fetched),
        )
        val expected = BankQuotes(Bank.ARDSHINBANK, BankRateType.NONCASH, today, mapOf(USD to FixedDecimal.parse("391")))

        // Do
        val actual = bankQuotes(Bank.ARDSHINBANK, today, snapshot)

        // Check
        assertEquals(expected, actual)
    }
}
