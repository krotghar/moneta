package app.moneta.feature.operations.recurring.wide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.operations.recurring.logic.MonthlyLoad
import app.moneta.feature.operations.recurring.logic.RecurringRefs
import kotlin.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

private const val STOP_TIMEOUT_MILLIS = 5_000L
private val LATEST_RATE = LocalDate(2100, 1, 1)

/** The obligatory spending of a month; `null` — there is no main currency to count it in. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MonthlyLoadViewModel(
    recurring: RecurringOperationRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
    private val exchangeRates: ExchangeRateRepository,
    private val rateConverter: RateConverter,
    private val clock: Clock,
    today: TodaySource,
) : ViewModel() {

    private val money = combine(
        accounts.observeAccounts(includeArchived = true),
        settings.observeBudgetSettings().map { it.mainCurrency }.distinctUntilChanged(),
    ) { list, main -> list to main }
        .flatMapLatest { (list, main) ->
            if (main == null) {
                flowOf(null)
            } else {
                converter(main, list.map { it.currency }.toSet() - main)
                    .map { toMain -> Triple(RecurringRefs(list, emptyList(), emptyList()), main, toMain) }
            }
        }

    val state: StateFlow<MonthlyLoad?> = combine(
        recurring.observeRecurringOperations(),
        recurring.observeHandled(),
        money,
        today.observeToday(),
    ) { rules, handled, sums, day ->
        sums?.let { (refs, main, toMain) -> MonthlyLoad.of(rules, handled, refs, day, main, toMain) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** Again whenever the latest rate of a currency involved changes. */
    private fun converter(main: CurrencyCode, foreign: Set<CurrencyCode>): Flow<(Money) -> Money?> {
        val none: (Money) -> Money? = { null }
        if (foreign.isEmpty()) return flowOf(none)
        val currencies = foreign + main
        val changes = (currencies - RatesCalendar.AMD).map { exchangeRates.observeRateOnOrBefore(it, RatesCalendar.AMD, LATEST_RATE) }
        return combine(changes) { it.toList() }.distinctUntilChanged().mapLatest {
            val date = RatesCalendar.today(clock)
            val table = rateConverter.table(currencies, date)
            val convert: (Money) -> Money? = { amount -> (table.convert(amount, main, date) as? Conversion.Converted)?.result }
            convert
        }
    }
}
