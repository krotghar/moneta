package app.moneta.feature.categories.state

import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.categories.logic.PayeeSpending
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.datetime.LocalDate

/** `null` until the rates are read, or when they cannot be: the list of payees does not wait for them. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun observePayeeSpending(
    accounts: AccountRepository,
    settings: SettingsRepository,
    exchangeRates: ExchangeRateRepository,
    converter: RateConverter,
    today: TodaySource,
): Flow<PayeeSpending?> = combine(
    accounts.observeAccounts(includeArchived = true),
    settings.observeBudgetSettings(),
    today.observeToday(),
    // SQLDelight notifies per table: any written rate fires this lookup.
    exchangeRates.observeRateOnOrBefore(CurrencyCode("USD"), RatesCalendar.AMD, LocalDate(1900, 1, 1)),
) { accountList, budgetSettings, day, _ -> Triple(accountList, budgetSettings.mainCurrency ?: RatesCalendar.AMD, day) }
    .mapLatest<_, PayeeSpending?> { (accountList, main, day) ->
        val currencies = accountList.associate { it.id to it.currency }
        val table = converter.table(currencies.values.toSet() + main, day)
        PayeeSpending(day, main, currencies) { amount, date -> (table.convert(amount, main, date) as? Conversion.Converted)?.result }
    }
    .onStart { emit(null) }
    .catch { emit(null) }
