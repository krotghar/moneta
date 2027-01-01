package app.moneta.feature.budget.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.model.category.CategoryId
import app.moneta.core.navigation.BudgetRoute
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.CategoryEditorRoute
import app.moneta.core.navigation.EnvelopeDetailsRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.SettingsRoute
import app.moneta.core.navigation.UncategorizedRoute
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.ui.BudgetScreen
import app.moneta.feature.budget.ui.BudgetSheet
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Clock
import kotlin.uuid.Uuid

fun NavGraphBuilder.budgetGraph(navigator: Navigator, onOpenOperations: (CategoryId, YearMonth) -> Unit) {
    composable<BudgetRoute> { entry ->
        BudgetDestination(
            month = entry.toRoute<BudgetRoute>().month,
            envelope = null,
            onBack = null,
            navigator = navigator,
            onOpenOperations = onOpenOperations,
        )
    }
    composable<EnvelopeDetailsRoute> { entry ->
        val route = entry.toRoute<EnvelopeDetailsRoute>()
        val envelope = runCatching { CategoryId(Uuid.parse(route.categoryId)) }.getOrNull()
        BudgetDestination(route.month, envelope, navigator::navigateBack, navigator, onOpenOperations)
    }
}

/**
 * [month] is `"YYYY-MM"`; without it the budget opens on the current month. [onBack] is `null` for the «Бюджет»
 * tab: it is a root, there is nothing to go back to.
 */
@Composable
private fun BudgetDestination(
    month: String?,
    envelope: CategoryId?,
    onBack: (() -> Unit)?,
    navigator: Navigator,
    onOpenOperations: (CategoryId, YearMonth) -> Unit,
) {
    val clock = koinInject<Clock>()
    val currentMonth = remember(clock) { clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.yearMonth }
    val initialMonth = remember(month) { month?.let { runCatching { YearMonth.parse(it) }.getOrNull() } } ?: currentMonth
    val viewModel = koinViewModel<BudgetViewModel>(key = "budget-$initialMonth") { parametersOf(initialMonth) }
    BudgetScreen(
        viewModel,
        currentMonth,
        allocateViewModel = { m -> koinViewModel<AllocateViewModel>(key = "allocate-$m") { parametersOf(m) } },
        tableViewModel = { koinViewModel<BudgetTableViewModel>() },
        initialSheet = envelope?.let { BudgetSheet.Envelope(it) },
        onBack = onBack,
        onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
        onPostRecurring = { id, date ->
            navigator.navigateTo(OperationEditorRoute(recurringId = id.value.toString(), occurrenceDate = date.toString()))
        },
        onNewCategory = { navigator.navigateTo(CategoryEditorRoute()) },
        onEditCategories = { navigator.navigateTo(CategoriesRoute) },
        onOpenUncategorized = { navigator.navigateTo(UncategorizedRoute) },
        onOpenCurrency = { navigator.navigateTo(SettingsRoute) },
        onOpenOperations = onOpenOperations,
    )
}
