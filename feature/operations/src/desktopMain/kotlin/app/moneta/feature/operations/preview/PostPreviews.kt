package app.moneta.feature.operations.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.KoinApplication
import org.koin.core.parameter.parametersOf

/** The «Коммунальные» rule of the canvas: 12 000 ֏ on the 28th, overdue on the preview day. */
private const val UTILITIES_MINOR = 1_200_000L
private val UTILITIES_PLAN_DATE = LocalDate(2026, 11, 28)

/** The «Провести» screens: the amount as in the rule, and an edited one with the switch «Новая сумма для следующих». */
internal fun postPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("post-plain") { PostPreview(it, edited = false) },
    PreviewScreen("post-edited") { PostPreview(it, edited = true) },
)

@Composable
private fun PostPreview(app: KoinApplication, edited: Boolean) {
    val target = remember {
        val rule = runBlocking { app.koin.get<RecurringOperationRepository>().observeRecurringOperations().first() }
            .first { (it.details as? OperationDetails.Expense)?.amountMinor == UTILITIES_MINOR }
        EntryTarget.Post(rule.id, UTILITIES_PLAN_DATE)
    }
    if (edited) {
        val viewModel = koinViewModel<EntryViewModel> { parametersOf(target) }
        LaunchedEffect(viewModel) {
            viewModel.state.first { it is EntryUiState.Ready }
            viewModel.clearAmount()
            listOf(1, 3, 4, 5, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        }
    }
    EntryScreen(PreviewNavigator, target)
}
