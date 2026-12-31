package app.moneta.feature.operations.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.navigation.RecurringFormRoute as RecurringFormDestination
import app.moneta.feature.operations.recurring.RecurringFormRoute
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RecurringListRoute
import app.moneta.feature.operations.recurring.logic.RuleEnding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.core.parameter.parametersOf

private const val FORM_HEIGHT = 1200
private const val WIDE_HEIGHT = 800
private const val RENT_AMOUNT_MINOR = 25_000_000L
private val YEAR_DATE = LocalDate(2026, 12, 10)

/** The list of rules and the form of a rule in its variants. */
internal fun recurringPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("recurring-list") { RecurringListRoute(PreviewNavigator) },
    PreviewScreen("recurring-empty") { app ->
        remember(app) { runBlocking { deleteAllRules(app.koin) } }
        RecurringListRoute(PreviewNavigator)
    },
    PreviewScreen("recurring-form-new", FORM_HEIGHT) {
        NewForm { vm -> typeAmount(vm, "12000") }
    },
    PreviewScreen("recurring-form-month", FORM_HEIGHT) { app ->
        EditRentForm(app, menu = false)
    },
    PreviewScreen("recurring-form-days", FORM_HEIGHT) { app ->
        NewForm { vm ->
            fillRent(app.koin, vm)
            vm.setInterval(PeriodUnit.MONTH)
            vm.setCalendarMonth(false)
            vm.closeKeypad()
        }
    },
    PreviewScreen("recurring-form-week", FORM_HEIGHT) { app ->
        NewForm { vm ->
            fillRent(app.koin, vm)
            vm.setInterval(PeriodUnit.WEEK)
            vm.toggleWeekday(DayOfWeek.WEDNESDAY)
            vm.toggleWeekday(DayOfWeek.SATURDAY)
            vm.toggleWeekday(DayOfWeek.TUESDAY)
            vm.closeKeypad()
        }
    },
    PreviewScreen("recurring-form-year", FORM_HEIGHT) { app ->
        NewForm { vm ->
            fillRent(app.koin, vm)
            vm.setInterval(PeriodUnit.YEAR)
            vm.setStartDate(YEAR_DATE)
            vm.closeKeypad()
        }
    },
    PreviewScreen("recurring-form-ends-count", FORM_HEIGHT) { app ->
        NewForm { vm ->
            fillRent(app.koin, vm)
            vm.setEnding(RuleEnding.Count)
            vm.closeKeypad()
        }
    },
    PreviewScreen("recurring-form-edit-menu", FORM_HEIGHT) { app ->
        EditRentForm(app, menu = true)
    },
    PreviewScreen("recurring-wide", WIDE_HEIGHT, width = 1440) { RecurringListRoute(PreviewNavigator) },
    PreviewScreen("recurring-wide-form", FORM_HEIGHT, width = 1024) { app ->
        EditRentForm(app, menu = false)
    },
    PreviewScreen("recurring-wide-form-1440", FORM_HEIGHT, width = 1440) { app ->
        EditRentForm(app, menu = false)
    },
)

@Composable
private fun NewForm(setup: suspend (RecurringFormViewModel) -> Unit) {
    FormPreview(RecurringFormDestination(), menu = false, setup = setup)
}

@Composable
private fun EditRentForm(app: KoinApplication, menu: Boolean) {
    val rent = remember(app) { runBlocking { rules(app.koin).first { it.isRent() } } }
    FormPreview(RecurringFormDestination(recurringId = rent.id.value.toString()), menu = menu, setup = {})
}

/** The form is opened through its own view model, so the preview can drive it as a user would. */
@Composable
private fun FormPreview(route: RecurringFormDestination, menu: Boolean, setup: suspend (RecurringFormViewModel) -> Unit) {
    val viewModel = koinViewModel<RecurringFormViewModel> { parametersOf(route) }
    LaunchedEffect(viewModel) {
        viewModel.state.first { it is RecurringFormUiState.Ready }
        setup(viewModel)
    }
    RecurringFormRoute(PreviewNavigator, route, menu)
}

private suspend fun rules(koin: Koin): List<RecurringOperation> = koin.get<RecurringOperationRepository>().observeRecurringOperations().first()

private fun RecurringOperation.isRent(): Boolean = (details as? OperationDetails.Expense)?.amountMinor == RENT_AMOUNT_MINOR

private suspend fun deleteAllRules(koin: Koin) {
    val repository = koin.get<RecurringOperationRepository>()
    rules(koin).forEach { repository.delete(it.id) }
}

private fun typeAmount(viewModel: RecurringFormViewModel, digits: String) {
    digits.forEach { viewModel.onKey(KeypadKey.Digit(it.digitToInt())) }
}

/** The amount, the category «Аренда» and the payee of the rent rule of the seed. */
private suspend fun fillRent(koin: Koin, viewModel: RecurringFormViewModel) {
    typeAmount(viewModel, "250000")
    val category = koin.get<CategoryRepository>().observeCategories().first().first { it.name == "Аренда" }
    viewModel.selectCategory(category.id)
    val payee = koin.get<PayeeRepository>().observePayees().first().first { it.name == "Арендодатель" }
    viewModel.applyPayee(app.moneta.feature.operations.picker.PayeePick(payee.id, payee.name))
}
