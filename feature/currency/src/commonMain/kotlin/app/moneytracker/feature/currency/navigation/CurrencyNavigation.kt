package app.moneytracker.feature.currency.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.navigation.CurrenciesRoute
import app.moneytracker.core.navigation.CurrencyCalculatorRoute
import app.moneytracker.core.navigation.CurrencyRatesRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.currency.calculator.CurrencyCalculatorScreen
import app.moneytracker.feature.currency.history.CurrencyHistoryScreen
import app.moneytracker.feature.currency.rates.CurrencyRatesScreen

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
