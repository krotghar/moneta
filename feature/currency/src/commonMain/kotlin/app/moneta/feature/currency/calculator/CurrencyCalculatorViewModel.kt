package app.moneta.feature.currency.calculator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.CalcKey
import app.moneta.core.designsystem.mapping.bankName
import app.moneta.core.designsystem.mapping.bankSourceLabel
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BankRateRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.TrackedCurrencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import kotlin.time.Clock

/** «Калькулятор валют»: the typed expression and the source currency live here, nothing is stored. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CurrencyCalculatorViewModel(
    tracked: TrackedCurrencies,
    repository: ExchangeRateRepository,
    clock: Clock,
    accounts: AccountRepository,
    private val bankRates: BankRateRepository,
    private val bankRatesRefresher: BankRatesRefresher,
) : ViewModel() {
    private val today = RatesCalendar.today(clock)
    private val expression = MutableStateFlow(CalcExpression())

    private val _typed = MutableStateFlow("")

    /** What the amount field of a wide window holds; the keypad of the phone does not use it. */
    val typed: StateFlow<String> = _typed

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

    /** Picked in the source menu; nothing is saved, the official rates are the default. */
    private val chosenRateSource = MutableStateFlow<CalcRateSource>(CalcRateSource.Cba)

    private val bankOptions = accounts.observeAccounts(includeArchived = false)
        .map { list -> list.mapNotNull { it.rateBank }.distinct().sortedBy { it.ordinal } }
        .distinctUntilChanged()

    private val activeRateSource = combine(chosenRateSource, bankOptions) { chosen, banks ->
        if (chosen is CalcRateSource.Bank && chosen.bank !in banks) CalcRateSource.Cba else chosen
    }.distinctUntilChanged()

    private val refreshedBanks = mutableSetOf<Bank>()

    private val quotes = activeRateSource.flatMapLatest { chosen ->
        if (chosen is CalcRateSource.Bank) flow { emit(loadQuotes(chosen.bank)) } else flowOf<BankQuotes?>(null)
    }

    private val currencyInputs = combine(rates, expression, chosenSource, pinnedSource) { rates, expression, chosen, pinned ->
        val currencies = listOf(RatesCalendar.AMD) + rates.keys
        val source = listOfNotNull(chosen, pinned).firstOrNull { it in currencies } ?: defaultCalcSource(rates)
        Triple(rates, expression, source)
    }

    val state: StateFlow<CalculatorState> = combine(currencyInputs, activeRateSource, bankOptions, quotes) { (rates, expression, source), rateSource, banks, bank ->
        val options = listOf(CalcSourceOptionUi(CalcRateSource.Cba, SOURCE_CBA_NAME, "официальный курс", rateSource == CalcRateSource.Cba)) +
            banks.map { CalcSourceOptionUi(CalcRateSource.Bank(it), bankName(it), bankSourceLabel(it).replace(" курс", ""), rateSource == CalcRateSource.Bank(it)) }
        buildCalculatorState(rates, expression, source, today, bank, rateSource, options)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        loadingCalculatorState(expression.value, today),
    )

    fun onKey(key: CalcKey) {
        expression.value = expression.value.press(key)
    }

    /** A text that is not an expression is kept in the field and leaves the previous amount. */
    fun onText(text: String) {
        _typed.value = text
        CalcExpression.parse(text)?.let { expression.value = it }
    }

    fun selectSource(currency: CurrencyCode) {
        chosenSource.value = currency
    }

    fun selectRateSource(source: CalcRateSource) {
        chosenRateSource.value = source
    }

    /** The latest snapshot of today or yesterday; none — one try to fetch the snapshots, then the second read. */
    private suspend fun loadQuotes(bank: Bank): BankQuotes? {
        suspend fun read(): BankQuotes? {
            val date = bankRates.latestSnapshotDate(bank, today.minus(DatePeriod(days = 1)), today) ?: return null
            return bankQuotes(bank, date, bankRates.snapshot(bank, date))
        }
        read()?.let { return it }
        if (!refreshedBanks.add(bank)) return null
        try {
            bankRatesRefresher.refreshIfStale()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
        return read()
    }
}
