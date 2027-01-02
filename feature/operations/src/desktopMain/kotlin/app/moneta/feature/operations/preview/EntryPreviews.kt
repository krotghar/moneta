package app.moneta.feature.operations.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.picker.PayeePickerPage
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.entry.debt.DebtEntryKind
import app.moneta.feature.operations.entry.debt.DebtEntryScreen
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.minusMonth
import kotlinx.datetime.yearMonth
import kotlin.time.Clock
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.core.parameter.parametersOf

private const val CAFE_NAME = "Кафе"

/** The entry screen with the category grid ordered by the typed amount, and the payee picker ordered by the category. */
internal fun entryPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("entry-grid") { app ->
        remember(app) { runBlocking { seedSuggestData(app.koin, PREVIEW_TODAY) } }
        EntryScreen(PreviewNavigator, EntryTarget.New)
    },
    PreviewScreen("entry-grid-by-amount") { app ->
        remember(app) { runBlocking { seedSuggestData(app.koin, PREVIEW_TODAY) } }
        TypedEntry()
    },
    PreviewScreen("entry-envelope") { app ->
        val cafe = remember(app) { runBlocking { seedEnvelopeData(app.koin) } }
        EnvelopeEntry(cafe, "3500")
    },
    PreviewScreen("entry-envelope-overspend") { app ->
        val cafe = remember(app) { runBlocking { seedEnvelopeData(app.koin) } }
        EnvelopeEntry(cafe, "40000")
    },
    PreviewScreen("entry-envelope-group") { app ->
        val group = remember(app) { runBlocking { seedEnvelopeGroup(app.koin) } }
        EnvelopeEntry(group, "3500")
    },
    PreviewScreen("entry-envelope-free") { app ->
        remember(app) { runBlocking { seedEnvelopeData(app.koin) } }
        EnvelopeEntry(null, "3500")
    },
    PreviewScreen("entry-envelope-income") { app ->
        remember(app) { runBlocking { seedEnvelopeData(app.koin) } }
        EnvelopeEntry(null, "150000", EntryKind.Income)
    },
    PreviewScreen("entry-envelope-past-month") { app ->
        val cafe = remember(app) { runBlocking { seedEnvelopeData(app.koin) } }
        EnvelopeEntry(cafe, "1000", pastMonth = true)
    },
    PreviewScreen("entry-debt") { app ->
        val person = remember(app) { runBlocking { app.koin.get<PayeeRepository>().observePayees().first().first().id } }
        remember(app) { runBlocking { seedDebt(app.koin, person) } }
        DebtEntryScreen(PreviewNavigator, DebtEntryTarget.New(person, DebtEntryKind.GIVE))
    },
    PreviewScreen("entry-debt-edit") { app ->
        val id = remember(app) {
            runBlocking { seedDebt(app.koin, app.koin.get<PayeeRepository>().observePayees().first().first().id) }
        }
        DebtEntryScreen(PreviewNavigator, DebtEntryTarget.Edit(id))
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

/** Types 1 500 ֏: after the pause the matching categories move to the front of the grid. */
@Composable
private fun TypedEntry() {
    val viewModel = koinViewModel<EntryViewModel> { parametersOf(EntryTarget.New) }
    LaunchedEffect(viewModel) {
        viewModel.state.first { it is EntryUiState.Ready }
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
    }
    EntryScreen(PreviewNavigator, EntryTarget.New)
}

/** Types [digits] into a new operation of [kind] with [category] (none — free money); [pastMonth] — a month ago. */
@Composable
private fun EnvelopeEntry(category: CategoryId?, digits: String, kind: EntryKind = EntryKind.Expense, pastMonth: Boolean = false) {
    val viewModel = koinViewModel<EntryViewModel> { parametersOf(EntryTarget.New) }
    val clock = koinInject<Clock>()
    LaunchedEffect(viewModel) {
        viewModel.state.first { it is EntryUiState.Ready }
        if (kind != EntryKind.Expense) viewModel.setKind(kind)
        if (pastMonth) viewModel.setDate(RatesCalendar.today(clock).minus(DatePeriod(months = 1)))
        if (category != null) viewModel.selectCategory(category)
        digits.forEach { viewModel.onKey(KeypadKey.Digit(it.digitToInt())) }
    }
    EntryScreen(PreviewNavigator, EntryTarget.New)
}

/**
 * [seedSuggestData] and 20 000 ֏ allocated to «Кафе» in the month the entry screen opens in (its clock) and in the
 * month before; returns «Кафе». Synthetic.
 */
private suspend fun seedEnvelopeData(koin: Koin): CategoryId {
    seedSuggestData(koin, PREVIEW_TODAY)
    val cafe = categoryId(koin, CAFE_NAME)
    val month = RatesCalendar.today(koin.get<Clock>()).yearMonth
    val allocated = Money(2_000_000, CurrencyCode("AMD"))
    koin.get<BudgetRepository>().setAllocations(listOf(AllocationChange(cafe, month, allocated), AllocationChange(cafe, month.minusMonth(), allocated)))
    return cafe
}

/** The money of «Жильё» lies in its subcategory. */
private suspend fun seedEnvelopeGroup(koin: Koin): CategoryId {
    seedSuggestData(koin, PREVIEW_TODAY)
    val month = RatesCalendar.today(koin.get<Clock>()).yearMonth
    koin.get<BudgetRepository>().setAllocations(listOf(AllocationChange(categoryId(koin, "Интернет"), month, Money(2_000_000, CurrencyCode("AMD")))))
    return categoryId(koin, "Жильё")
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

/** A debt of 45 000 ֏ already given to [person]. */
private suspend fun seedDebt(koin: Koin, person: PayeeId): OperationId {
    val account = koin.get<AccountRepository>().observeAccounts(includeArchived = false).first().first().id
    val details = OperationDetails.Debt(account, 4_500_000, DebtDirection.GIVEN, person)
    return koin.get<OperationRepository>().create(OperationInput(PREVIEW_TODAY, details, "до зарплаты", emptySet()))
}
