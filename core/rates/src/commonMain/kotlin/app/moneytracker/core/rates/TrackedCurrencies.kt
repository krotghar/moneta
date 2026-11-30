package app.moneytracker.core.rates

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Currencies whose rates are refreshed daily: of active accounts plus the main one, without AMD. */
interface TrackedCurrencies {
    fun observe(): Flow<Set<CurrencyCode>>
}

internal class RepositoryTrackedCurrencies(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
) : TrackedCurrencies {
    override fun observe(): Flow<Set<CurrencyCode>> =
        combine(accounts.observeAccounts(includeArchived = false), settings.observeBudgetSettings()) { list, budget ->
            (list.map { it.currency } + listOfNotNull(budget.mainCurrency)).toSet() - RatesCalendar.AMD
        }.distinctUntilChanged()
}
