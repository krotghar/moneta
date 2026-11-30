package app.moneytracker.feature.budget.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.EnvelopeDetailsRoute
import app.moneytracker.feature.budget.stub.BudgetStubScreen

fun NavGraphBuilder.budgetGraph(navigator: Navigator) {
    composable<BudgetRoute> { entry ->
        val route = entry.toRoute<BudgetRoute>()
        BudgetStubScreen(
            title = "Бюджет",
            details = "month = ${route.month}",
            actions = listOf(
                "Конверт" to { navigator.navigateTo(EnvelopeDetailsRoute("stub-category", "2026-11")) },
            ),
            onBack = navigator::navigateBack,
        )
    }
    composable<EnvelopeDetailsRoute> { entry ->
        val route = entry.toRoute<EnvelopeDetailsRoute>()
        BudgetStubScreen(
            title = "Расшифровка конверта",
            details = "categoryId = ${route.categoryId}, month = ${route.month}",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
}
