package app.moneta.feature.currency.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.navigation.CurrenciesRoute
import app.moneta.core.navigation.CurrencyCalculatorRoute
import app.moneta.core.navigation.CurrencyRatesRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.currency.calculator.CurrencyCalculatorScreen
import app.moneta.feature.currency.history.CurrencyHistoryScreen
import app.moneta.feature.currency.rates.CurrencyRatesScreen
import app.moneta.feature.currency.wide.CurrencySection

fun NavGraphBuilder.currencyGraph(navigator: Navigator) {
    composable<CurrenciesRoute> {
        if (isWideLayout()) {
            WideCurrencies(navigator)
        } else {
            CurrencyRatesScreen(
                onBack = navigator::navigateBack,
                onOpenCurrency = { navigator.navigateTo(CurrencyRatesRoute(it.value)) },
                onOpenCalculator = { navigator.navigateTo(CurrencyCalculatorRoute) },
            )
        }
    }
    composable<CurrencyCalculatorRoute> {
        if (isWideLayout()) WideCurrencies(navigator) else CurrencyCalculatorScreen(onBack = navigator::navigateBack)
    }
    composable<CurrencyRatesRoute> { entry ->
        val currency = CurrencyCode(entry.toRoute<CurrencyRatesRoute>().currencyCode)
        if (isWideLayout()) {
            WideCurrencies(navigator, start = currency)
        } else {
            CurrencyHistoryScreen(currency, onBack = navigator::navigateBack)
        }
    }
}

/** The section opened by a route of its own, outside «Ещё»: with «назад». */
@Composable
private fun WideCurrencies(navigator: Navigator, start: CurrencyCode? = null) {
    CurrencySection(
        header = { actions -> MtSectionHeader("Валюты", onBack = navigator::navigateBack, actions = actions) },
        start = start,
        onStartClosed = navigator::navigateBack,
    )
}
