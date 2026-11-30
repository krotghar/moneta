package app.moneytracker.feature.budget.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.EnvelopeDetailsRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.budget.state.BudgetViewModel
import app.moneytracker.feature.budget.ui.BudgetScreen
import app.moneytracker.feature.budget.ui.BudgetSheet
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Clock
import kotlin.uuid.Uuid

fun NavGraphBuilder.budgetGraph(navigator: Navigator) {
    composable<BudgetRoute> { entry ->
        BudgetDestination(month = entry.toRoute<BudgetRoute>().month, envelope = null, onBack = navigator::navigateBack)
    }
    composable<EnvelopeDetailsRoute> { entry ->
        val route = entry.toRoute<EnvelopeDetailsRoute>()
        val envelope = runCatching { CategoryId(Uuid.parse(route.categoryId)) }.getOrNull()
        BudgetDestination(month = route.month, envelope = envelope, onBack = navigator::navigateBack)
    }
}

/** [month] is `"YYYY-MM"`; without it the budget opens on the current month. */
@Composable
private fun BudgetDestination(month: String?, envelope: CategoryId?, onBack: () -> Unit) {
    val clock = koinInject<Clock>()
    val currentMonth = remember(clock) { clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.yearMonth }
    val initialMonth = remember(month) { month?.let { runCatching { YearMonth.parse(it) }.getOrNull() } } ?: currentMonth
    val viewModel = koinViewModel<BudgetViewModel>(key = "budget-$initialMonth") { parametersOf(initialMonth) }
    // The app root is still on plain MaterialTheme; drop this wrapper once the shell (2.1) uses MoneyTrackerTheme.
    MoneyTrackerTheme {
        BudgetScreen(viewModel, currentMonth, initialSheet = envelope?.let { BudgetSheet.Envelope(it) }, onBack = onBack)
    }
}
