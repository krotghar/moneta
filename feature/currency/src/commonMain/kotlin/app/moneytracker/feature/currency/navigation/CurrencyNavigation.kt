package app.moneytracker.feature.currency.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.CurrenciesRoute
import app.moneytracker.core.navigation.CurrencyRatesRoute
import app.moneytracker.feature.currency.stub.CurrencyStubScreen

fun NavGraphBuilder.currencyGraph(navigator: Navigator) {
    composable<CurrenciesRoute> {
        CurrencyStubScreen(
            title = "Валюты и курсы",
            details = "CurrenciesRoute",
            actions = listOf(
                "Курсы USD" to { navigator.navigateTo(CurrencyRatesRoute("USD")) },
            ),
            onBack = navigator::navigateBack,
        )
    }
    composable<CurrencyRatesRoute> { entry ->
        val route = entry.toRoute<CurrencyRatesRoute>()
        CurrencyStubScreen(
            title = "Курсы валюты",
            details = "currencyCode = ${route.currencyCode}",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
}
