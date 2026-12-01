package app.moneytracker.feature.currency.calculator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.designsystem.component.CalcKey
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.core.rates.TrackedCurrencies
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Clock

/** «Калькулятор валют»: the typed expression and the source currency live here, nothing is stored. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CurrencyCalculatorViewModel(
    tracked: TrackedCurrencies,
    repository: ExchangeRateRepository,
    clock: Clock,
) : ViewModel() {
    private val today = RatesCalendar.today(clock)
    private val expression = MutableStateFlow(CalcExpression())

    /** Picked by touching a row; `null` — the pinned default. */
    private val chosenSource = MutableStateFlow<CurrencyCode?>(null)

    /** The default source, fixed at the first non-empty rates: later rates never move it under the typing hand. */
    private val pinnedSource = MutableStateFlow<CurrencyCode?>(null)

    private val rates = tracked.observe().flatMapLatest { currencies ->
        val sorted = currencies.filter { it != RatesCalendar.AMD }.sortedBy { it.value }
        if (sorted.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(sorted.map { currency ->
                repository.observeRateOnOrBefore(currency, RatesCalendar.AMD, today).map { currency to it }
            }) { it.toMap() }
        }
    }.onEach { rates ->
        if (pinnedSource.value == null && rates.isNotEmpty()) pinnedSource.value = defaultCalcSource(rates)
    }

    val state: StateFlow<CalculatorState> = combine(rates, expression, chosenSource, pinnedSource) { rates, expression, chosen, pinned ->
        val currencies = listOf(RatesCalendar.AMD) + rates.keys
        val source = listOfNotNull(chosen, pinned).firstOrNull { it in currencies } ?: defaultCalcSource(rates)
        buildCalculatorState(rates, expression, source, today)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        loadingCalculatorState(expression.value, today),
    )

    fun onKey(key: CalcKey) {
        expression.value = expression.value.press(key)
    }

    fun selectSource(currency: CurrencyCode) {
        chosenSource.value = currency
    }
}
