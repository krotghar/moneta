package app.moneytracker.feature.currency.calculator

import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.mapping.bankName
import app.moneytracker.core.designsystem.mapping.usesRateAm
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.feature.currency.ui.formatDate
import kotlinx.datetime.LocalDate

/** Row of the other currencies: [amount] is `null` («—») when there is no rate or the expression divides by zero. */
internal data class CalcRow(val currency: CurrencyCode, val sub: String, val amount: String?, val enabled: Boolean)

/** What the rates come from: the Central Bank's official ones or the sell rates of a bank. */
internal sealed interface CalcRateSource {
    data object Cba : CalcRateSource

    data class Bank(val bank: app.moneytracker.core.model.rate.Bank) : CalcRateSource
}

/** A row of the «Источник курса» menu. */
internal data class CalcSourceOptionUi(val source: CalcRateSource, val name: String, val sub: String, val checked: Boolean)

/** The sell rates of [bank] of one day, the card ones when the snapshot has them, else the non-cash ones. */
internal data class BankQuotes(
    val bank: Bank,
    val type: BankRateType,
    val date: LocalDate,
    val sell: Map<CurrencyCode, FixedDecimal>,
)

/** Quotes of [bank] from its snapshot of [date]; `null` when the snapshot has no card and no non-cash sell rate. */
internal fun bankQuotes(bank: Bank, date: LocalDate, snapshot: List<BankRate>): BankQuotes? {
    val type = listOf(BankRateType.CARD, BankRateType.NONCASH).firstOrNull { wanted ->
        snapshot.any { it.type == wanted && it.sell != null }
    } ?: return null
    val sell = snapshot.filter { it.type == type }.mapNotNull { row -> row.sell?.let { row.currency to it } }.toMap()
    return BankQuotes(bank, type, date, sell)
}

/** [loading] — the rates have not arrived yet: no source currency to show. [rateDate] is the latest date among the rates used, `null` when there is none. */
internal data class CalculatorState(
    val source: CurrencyCode,
    val sourceLabel: String,
    val sourceSign: String,
    val valueText: String,
    val expressionText: String?,
    val rateDate: LocalDate?,
    val today: LocalDate,
    val rows: List<CalcRow>,
    val loading: Boolean = false,
    val rateSource: CalcRateSource = CalcRateSource.Cba,
    val sourceOptions: List<CalcSourceOptionUi> = emptyList(),
    /** The chip of the source: «ЦБ Армении», «Ардшинбанк». */
    val sourceName: String = SOURCE_CBA_NAME,
    /** Beside the chip: which rate and of which day, or that the bank has no rate yet. */
    val sourceCaption: String = "",
    /** The rates are from rate.am: the link «по данным rate.am» goes under the caption. */
    val rateAm: Boolean = false,
)

internal const val SOURCE_CBA_NAME = "ЦБ Армении"
private const val CBA_SUFFIX = " · ЦБ"
private const val NO_BANK_RATE_CAPTION = "курса банка ещё нет — по ЦБ"

private val ONE = FixedDecimal.parse("1")

/** The screen before the first rates arrive. */
internal fun loadingCalculatorState(expression: CalcExpression, today: LocalDate): CalculatorState {
    val result = expression.evaluate()
    return CalculatorState(
        source = RatesCalendar.AMD,
        sourceLabel = "Сумма",
        sourceSign = "",
        valueText = fieldValueText(expression, result),
        expressionText = expressionText(expression),
        rateDate = null,
        today = today,
        rows = emptyList(),
        loading = true,
    )
}

/** The first tracked currency (by code) that has a rate; drams when there is none. */
internal fun defaultCalcSource(rates: Map<CurrencyCode, ExchangeRate?>): CurrencyCode =
    rates.entries.firstOrNull { it.value != null }?.key ?: RatesCalendar.AMD

/**
 * State of the calculator for [source]: drams first, then [rates] in their order, the source itself left out.
 * A currency without a rate gets a disabled row with a dash.
 */
internal fun buildCalculatorState(
    rates: Map<CurrencyCode, ExchangeRate?>,
    expression: CalcExpression,
    source: CurrencyCode,
    today: LocalDate,
    quotes: BankQuotes? = null,
    rateSource: CalcRateSource = CalcRateSource.Cba,
    sourceOptions: List<CalcSourceOptionUi> = emptyList(),
): CalculatorState {
    val bank = quotes?.takeIf { rateSource is CalcRateSource.Bank && rateSource.bank == it.bank }
    val currencies = listOf(RatesCalendar.AMD) + rates.keys
    val result = expression.evaluate()
    val sourceRate = rateOf(source, rates, bank)
    val rows = currencies.filter { it != source }.map { currency ->
        val rate = rateOf(currency, rates, bank)
        if (rate == null || sourceRate == null) {
            CalcRow(currency, "курса ещё нет", null, enabled = rate != null)
        } else {
            val official = listOf(currency to rate, source to sourceRate).filter { (code, quote) -> code != RatesCalendar.AMD && !quote.bank }
            val cba = if (bank != null && official.isNotEmpty()) CBA_SUFFIX else ""
            val market = if (official.any { it.second.source == RateSource.MARKET }) " · рыночный" else ""
            val decimals = rowDecimals(currency)
            val amount = when (result) {
                CalcResult.DivisionByZero -> null
                CalcResult.Empty -> formatRowAmount(convert(Rational.of(0), sourceRate.value, rate.value, decimals), decimals, currency)
                is CalcResult.Value -> formatRowAmount(convert(result.value, sourceRate.value, rate.value, decimals), decimals, currency)
            }
            CalcRow(currency, crossRateText(source, sourceRate.value, currency, rate.value) + cba + market, amount, enabled = true)
        }
    }
    return CalculatorState(
        source = source,
        sourceLabel = "Сумма в ${source.value}",
        sourceSign = currencySymbol(source),
        valueText = fieldValueText(expression, result),
        expressionText = expressionText(expression),
        rateDate = rates.values.filterNotNull().maxOfOrNull { it.date },
        today = today,
        rows = rows,
        rateSource = rateSource,
        sourceOptions = sourceOptions,
        sourceName = (rateSource as? CalcRateSource.Bank)?.let { bankName(it.bank) } ?: SOURCE_CBA_NAME,
        sourceCaption = sourceCaption(rateSource, bank, rates, today),
        rateAm = rateSource is CalcRateSource.Bank && bank != null && usesRateAm(rateSource.bank),
    )
}

private fun sourceCaption(rateSource: CalcRateSource, bank: BankQuotes?, rates: Map<CurrencyCode, ExchangeRate?>, today: LocalDate): String {
    if (rateSource is CalcRateSource.Cba) {
        val date = rates.values.filterNotNull().maxOfOrNull { it.date }
        return if (date == null) "официальный" else "официальный на ${formatDate(date, today)}"
    }
    if (bank == null) return NO_BANK_RATE_CAPTION
    val kind = if (bank.type == BankRateType.CARD) "карточный" else "безналичный"
    return "$kind, продажа · ${formatDate(bank.date, today)}"
}

/** A rate to AMD, its official source (`null` for AMD and for a bank) and whether a bank quoted it. */
private data class Quote(val value: FixedDecimal, val source: RateSource?, val bank: Boolean)

/** Rate to AMD: the sell rate of [bank] when it quotes the currency, else the official one; drams are 1. */
private fun rateOf(currency: CurrencyCode, rates: Map<CurrencyCode, ExchangeRate?>, bank: BankQuotes?): Quote? {
    if (currency == RatesCalendar.AMD) return Quote(ONE, null, bank = false)
    bank?.sell?.get(currency)?.let { return Quote(it, null, bank = true) }
    return rates[currency]?.let { Quote(it.rate, it.source, bank = false) }
}
