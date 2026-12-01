package app.moneytracker.feature.currency.calculator

import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.RatesCalendar
import kotlinx.datetime.LocalDate

/** Row of the other currencies: [amount] is `null` («—») when there is no rate or the expression divides by zero. */
internal data class CalcRow(val currency: CurrencyCode, val sub: String, val amount: String?, val enabled: Boolean)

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
)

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
): CalculatorState {
    val currencies = listOf(RatesCalendar.AMD) + rates.keys
    val result = expression.evaluate()
    val sourceRate = rateOf(source, rates)
    val rows = currencies.filter { it != source }.map { currency ->
        val rate = rateOf(currency, rates)
        if (rate == null || sourceRate == null) {
            CalcRow(currency, "курса ещё нет", null, enabled = rate != null)
        } else {
            val market = if (RateSource.MARKET in listOf(rate.second, sourceRate.second)) " · рыночный" else ""
            val decimals = rowDecimals(currency)
            val amount = when (result) {
                CalcResult.DivisionByZero -> null
                CalcResult.Empty -> formatRowAmount(convert(Rational.of(0), sourceRate.first, rate.first, decimals), decimals, currency)
                is CalcResult.Value -> formatRowAmount(convert(result.value, sourceRate.first, rate.first, decimals), decimals, currency)
            }
            CalcRow(currency, crossRateText(source, sourceRate.first, currency, rate.first) + market, amount, enabled = true)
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
    )
}

/** Rate to AMD and its source; drams are 1 and never market. */
private fun rateOf(currency: CurrencyCode, rates: Map<CurrencyCode, ExchangeRate?>): Pair<FixedDecimal, RateSource?>? =
    if (currency == RatesCalendar.AMD) ONE to null else rates[currency]?.let { it.rate to it.source }
