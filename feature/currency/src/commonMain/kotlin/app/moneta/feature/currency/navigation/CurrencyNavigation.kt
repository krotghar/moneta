package app.moneta.feature.currency.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.navigation.CurrenciesRoute
import app.moneta.core.navigation.CurrencyCalculatorRoute
import app.moneta.core.navigation.CurrencyRatesRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.currency.calculator.CurrencyCalculatorScreen
import app.moneta.feature.currency.history.CurrencyHistoryScreen
import app.moneta.feature.currency.rates.CurrencyRatesScreen

fun NavGraphBuilder.currencyGraph(navigator: Navigator) {
    composable<CurrenciesRoute> {
        CurrencyRatesScreen(
            onBack = navigator::navigateBack,
            onOpenCurrency = { navigator.navigateTo(CurrencyRatesRoute(it.value)) },
            onOpenCalculator = { navigator.navigateTo(CurrencyCalculatorRoute) },
        )
    }
    composable<CurrencyCalculatorRoute> {
        CurrencyCalculatorScreen(onBack = navigator::navigateBack)
    }
    composable<CurrencyRatesRoute> { entry ->
        val route = entry.toRoute<CurrencyRatesRoute>()
        CurrencyHistoryScreen(CurrencyCode(route.currencyCode), onBack = navigator::navigateBack)
    }
}
