package app.moneta.feature.operations.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.picker.PayeePickerPage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.koin.compose.getKoin
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.core.parameter.parametersOf

private const val CAFE_NAME = "Кафе"
private const val GROCERIES_NAME = "Продукты"

/** The entry screen with the category suggested by the typed amount, and the payee picker ordered by the category. */
internal fun entryPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("entry-suggest") { app ->
        remember(app) { runBlocking { seedSuggestData(app.koin, PREVIEW_TODAY) } }
        EntryScreen(PreviewNavigator, EntryTarget.New)
    },
    PreviewScreen("entry-suggest-cafe") { app ->
        remember(app) { runBlocking { seedSuggestData(app.koin, PREVIEW_TODAY) } }
        TypedEntry(categoryName = null)
    },
    PreviewScreen("entry-suggest-touched") { app ->
        remember(app) { runBlocking { seedSuggestData(app.koin, PREVIEW_TODAY) } }
        TypedEntry(categoryName = GROCERIES_NAME)
    },
    PreviewScreen("payee-by-category") { app ->
        val cafe = remember(app) {
            runBlocking {
                seedSuggestData(app.koin, PREVIEW_TODAY)
                categoryId(app.koin, CAFE_NAME)
            }
        }
        PayeePickerPage(OperationKind.EXPENSE, cafe, hasPayee = false, onPick = {}, onClear = {}, onBack = {})
    },
    PreviewScreen("payee-no-category") { app ->
        remember(app) { runBlocking { seedSuggestData(app.koin, PREVIEW_TODAY) } }
        PayeePickerPage(OperationKind.EXPENSE, null, hasPayee = false, onPick = {}, onClear = {}, onBack = {})
    },
)

/** Types 1 500 ֏; with [categoryName] the category is chosen by hand first. */
@Composable
private fun TypedEntry(categoryName: String?) {
    val viewModel = koinViewModel<EntryViewModel> { parametersOf(EntryTarget.New) }
    val koin = getKoin()
    LaunchedEffect(viewModel) {
        viewModel.state.first { it is EntryUiState.Ready }
        categoryName?.let { viewModel.selectCategory(categoryId(koin, it)) }
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
    }
    EntryScreen(PreviewNavigator, EntryTarget.New)
}

private suspend fun categoryId(koin: Koin, name: String): CategoryId =
    koin.get<CategoryRepository>().observeCategories(includeArchived = false).first().first { it.name == name }.id

/**
 * On top of [seedPreviewData]: eight «Такси» rides (the most frequent category, so the default one), three «Кафе»
 * expenses and one at a bakery, all on the card. Synthetic.
 */
private suspend fun seedSuggestData(koin: Koin, today: LocalDate) {
    val accounts = koin.get<AccountRepository>().observeAccounts().first()
    val card = accounts.first { it.name == "Карта Ameria" }.id
    val categories = koin.get<CategoryRepository>()
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()
    val cafe = categories.create(CategoryInput(null, CAFE_NAME, CategoryKind.EXPENSE, false, 2, "local_cafe"))
    val taxi = categories.create(CategoryInput(null, "Такси", CategoryKind.EXPENSE, false, 5, "local_taxi"))
    val yandex = payees.create("Яндекс Go")
    val coffeeShop = payees.create("Кофейня «Джаз»")
    val bakery = payees.create("Пекарня у дома")

    suspend fun expense(daysAgo: Int, drams: Long, category: CategoryId, payee: PayeeId) {
        val details = OperationDetails.Expense(card, drams * 100, category, payee)
        operations.create(OperationInput(today.minus(DatePeriod(days = daysAgo)), details, null, emptySet()))
    }
    listOf(1_800L, 2_000L, 2_100L, 2_300L, 2_600L, 1_900L, 2_200L, 2_400L).forEachIndexed { index, drams ->
        expense(index * 3 + 1, drams, taxi, yandex)
    }
    listOf(1_400L, 1_500L, 1_600L).forEachIndexed { index, drams -> expense(index * 7 + 2, drams, cafe, coffeeShop) }
    expense(10, 1_500, cafe, bakery)
}
