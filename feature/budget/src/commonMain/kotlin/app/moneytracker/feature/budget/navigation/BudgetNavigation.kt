package app.moneytracker.feature.budget.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.CategoryEditorRoute
import app.moneytracker.core.navigation.EnvelopeDetailsRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.budget.state.AllocateViewModel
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
        BudgetDestination(month = entry.toRoute<BudgetRoute>().month, envelope = null, onBack = null, navigator = navigator)
    }
    composable<EnvelopeDetailsRoute> { entry ->
        val route = entry.toRoute<EnvelopeDetailsRoute>()
        val envelope = runCatching { CategoryId(Uuid.parse(route.categoryId)) }.getOrNull()
        BudgetDestination(month = route.month, envelope = envelope, onBack = navigator::navigateBack, navigator = navigator)
    }
}

/**
 * [month] is `"YYYY-MM"`; without it the budget opens on the current month. [onBack] is `null` for the «Бюджет»
 * tab: it is a root, there is nothing to go back to.
 */
@Composable
private fun BudgetDestination(month: String?, envelope: CategoryId?, onBack: (() -> Unit)?, navigator: Navigator) {
    val clock = koinInject<Clock>()
    val currentMonth = remember(clock) { clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.yearMonth }
    val initialMonth = remember(month) { month?.let { runCatching { YearMonth.parse(it) }.getOrNull() } } ?: currentMonth
    val viewModel = koinViewModel<BudgetViewModel>(key = "budget-$initialMonth") { parametersOf(initialMonth) }
    BudgetScreen(
        viewModel,
        currentMonth,
        allocateViewModel = { m -> koinViewModel<AllocateViewModel>(key = "allocate-$m") { parametersOf(m) } },
        initialSheet = envelope?.let { BudgetSheet.Envelope(it) },
        onBack = onBack,
        onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
        onNewCategory = { navigator.navigateTo(CategoryEditorRoute()) },
    )
}
