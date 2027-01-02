package app.moneta.feature.budget.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.TagRepository
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Rule
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val december = YearMonth(2026, 12)
private val today = LocalDate(2026, 12, 10)

/** The month of the budget on a phone: what its plates, rows and month switch lead to. */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class BudgetMonthTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@BudgetMonthTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val settings = application.koin.get<SettingsRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = application.koin.get(),
        rates = application.koin.get(),
        expectedRecurring = NoExpectedRecurring,
        recurringPlanner = RecurringPlanner(application.koin.get(), { flowOf(today) }),
        today = { flowOf(today) },
        computeDispatcher = dispatcher,
    )
    private val budget = application.koin.get<BudgetRepository>()
    private val undo = UndoHistory()
    private val opened = mutableListOf<OperationId>()
    private var home = CategoryId.UNCATEGORIZED
    private var scene: ImageComposeScene? = null
    private var time = 0L
    private var width by mutableStateOf(400)
    private lateinit var shown: BudgetViewModel

    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
        models.viewModelStore.clear()
        Dispatchers.resetMain()
        application.close()
    }

    private fun <T> await(call: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { call() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    /** «Food», «Cafe» and the group «Home» with «Rent»; [overspent] of the first two have spending and no money. */
    private fun show(overspent: Int = 0, direct: Boolean = false) {
        await {
            settings.setMainCurrency(AMD)
            settings.setBudgetStartMonth(october)
            val food = categories.create(input("Food"))
            val cafe = categories.create(input("Cafe"))
            home = categories.create(input("Home"))
            val rent = categories.create(input("Rent", home))
            val card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 1_000_000, LocalDate(2026, 1, 1), null))
            suspend fun spend(category: CategoryId) {
                operations.create(OperationInput(today, OperationDetails.Expense(card, 100_00, category, null), null, emptySet()))
            }
            listOf(food, cafe).take(overspent).forEach { spend(it) }
            if (direct) spend(home)
            service.setAllocated(rent, december, Money(500_00, AMD))
        }
        val viewModel = BudgetViewModel(
            service, categories, accounts, operations, application.koin.get<PayeeRepository>(), settings,
            application.koin.get<RecurringOperationRepository>(), { flowOf(today) }, application.koin.get<TagRepository>(), december,
        )
        shown = viewModel
        scene = ImageComposeScene(1_000, 900, Density(1f), dispatcher) {
            CompositionLocalProvider(
                LocalWindowLayout provides WindowLayout(width.dp, 900.dp),
                LocalViewModelStoreOwner provides models,
                LocalNavigationEventDispatcherOwner provides navigation,
            ) {
                MonetaTheme(darkTheme = false) {
                    BudgetScreen(
                        viewModel, december,
                        allocateViewModel = { month -> remember(month) { AllocateViewModel(service, categories, month) } },
                        tableViewModel = { remember { BudgetTableViewModel(service, categories, undo) } },
                        onOpenOperation = { opened += it },
                    )
                }
            }
        }
        frames()
    }

    private fun input(name: String, parent: CategoryId? = null) = CategoryInput(parent, name, CategoryKind.EXPENSE, false, null, null)

    private fun frames() = repeat(60) {
        dispatcher.scheduler.runCurrent()
        time += 16_000_000L
        scene?.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene!!.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun texts(): List<String> =
        nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    /** The innermost button that says [text], pressed as a screen reader presses it. */
    private fun activate(text: String) {
        fun says(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true ||
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(text) == true ||
                node.children.any(::says)
        nodes().last { SemanticsActions.OnClick in it.config && says(it) }.config[SemanticsActions.OnClick].action!!.invoke()
        frames()
    }

    @Test
    fun `WHEN one envelope is overspent and cover is pressed EXPECT the move to it`() {
        // Prepare
        show(overspent = 1)
        val expected = true to false

        // Do
        activate("Покрыть")
        val actual = ("Откуда" in texts()) to (coverAllText(Money(200_00, AMD)) in texts())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two envelopes are overspent and cover is pressed EXPECT the list of them`() {
        // Prepare
        show(overspent = 2)
        val expected = false to true

        // Do
        activate("Покрыть")
        val actual = ("Откуда" in texts()) to (coverAllText(Money(200_00, AMD)) in texts())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the arrow of a group is pressed EXPECT it folded and no card opened`() {
        // Prepare
        show()
        val expected = false to false

        // Do
        activate("Свернуть подкатегории")
        val actual = ("Rent" in texts()) to (MOVE_TO_ENVELOPE in texts())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row of a group is pressed EXPECT its card and the group left open`() {
        // Prepare
        show()
        val expected = true to true

        // Do
        activate("Home")
        val actual = ("Распределено в подкатегории" in texts()) to ("Свернуть подкатегории" in nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month is chosen in the list EXPECT it shown`() {
        // Prepare
        show()
        val expected = october

        // Do
        activate("Декабрь 2026")
        activate("Октябрь 2026")
        val actual = shown.selectedMonth.value

        // Check
        assertEquals(expected, actual)
    }

    private fun allocated(): List<Long> = await {
        budget.observeAllocations(december, december).first().map { it.amount.amountMinor }.sorted()
    }

    @Test
    fun `WHEN all is covered and the step is taken back EXPECT every sum as before`() {
        // Prepare
        show(overspent = 2)
        val expected = Triple(listOf(100_00L, 100_00L, 500_00L), true, listOf(0L, 0L, 500_00L))

        // Do
        activate("Покрыть")
        activate(coverAllText(Money(200_00, AMD)))
        val covered = allocated()
        val notice = checkNotNull(undo.notice.value)
        await { undo.undo(notice) }
        frames()
        val actual = Triple(covered, notice.onPhone, allocated())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group itself is in the red EXPECT its card to cover it and to take for it`() {
        // Prepare
        show(direct = true)
        val expected = true to true

        // Do
        activate("Home")
        val actual = ("Покрыть из Свободных · 100" in texts()) to (TAKE_FROM_ENVELOPE in texts())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group itself is in the red EXPECT it in the list of overspending and covered from there`() {
        // Prepare
        show(overspent = 1, direct = true)
        val expected = true to true

        // Do
        activate("Покрыть")
        val listed = GROUP_CAPTION in texts()
        activate(GROUP_CAPTION)
        val actual = listed to ("Сумма перевода" in texts())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a group is covered from its row of the overspending EXPECT neither it nor its subcategory left there`() {
        // Prepare
        show(direct = true)
        await {
            val card = accounts.observeAccounts().first().single().id
            val rent = categories.observeCategories(includeArchived = false).first().first { it.name == "Rent" }.id
            operations.create(OperationInput(today, OperationDetails.Expense(card, 600_00, rent, null), null, emptySet()))
        }
        frames()
        val expected = 2 to emptyList<String>()

        // Do
        val before = overspent().size
        activate("Покрыть")
        activate(GROUP_CAPTION)
        activate("Перевести")
        val actual = before to overspent()

        // Check
        assertEquals(expected, actual)
    }

    private fun overspent(): List<String> = (shown.state.value as BudgetUiState.Ready).overspent.map { it.name }

    @Test
    fun `WHEN the group has no money of its own EXPECT its amount set from the card`() {
        // Prepare
        show()
        val expected = true

        // Do
        activate("Home")
        activate("Изменить сумму")
        val actual = "Доступно после правки" in texts()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount of a group is edited EXPECT it named by the group`() {
        // Prepare
        show()
        val expected = listOf("Распределено на группу")

        // Do
        activate("Home")
        activate("Изменить сумму")
        val actual = texts().filter { it == "Распределено на группу" || it == "Распределено в декабре" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount of an envelope is edited EXPECT it named by the month`() {
        // Prepare
        show()
        val expected = listOf("Распределено в декабре")

        // Do
        activate("Rent")
        val actual = texts().filter { it == "Распределено на группу" || it == "Распределено в декабре" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspending is covered in the allocation EXPECT the money of a group left as it was`() {
        // Prepare
        show(overspent = 1, direct = true)
        await { service.setAllocated(home, december, Money(50_00, AMD)) }
        frames()
        val expected = listOf(50_00L, 100_00L, 500_00L)

        // Do
        activate("Распределить")
        activate("Покрыть перерасход · 100")
        val actual = allocated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount of a group is changed from its card over the allocation EXPECT it written`() {
        // Prepare
        show()
        val expected = listOf(7_00L, 500_00L)

        // Do
        activate("Распределить")
        activate("Home")
        activate("Изменить сумму")
        activate("7")
        activate("Сохранить сумму")
        val actual = allocated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window widens over the amount of a group typed in the allocation EXPECT it kept to be saved`() {
        // Prepare
        show()
        val expected = listOf(7_00L, 500_00L)

        // Do
        activate("Распределить")
        activate("Home")
        activate("Изменить сумму")
        activate("7")
        width = 1_000
        frames()
        activate("Сохранить сумму")
        val actual = allocated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation of a card is pressed EXPECT it opened and the card kept`() {
        // Prepare
        show(overspent = 1)
        val expected = 1 to true

        // Do
        activate("Перерасход · 100\u00A0֏")
        activate("10 дек")
        val actual = opened.size to ("Покрыть из Свободных · 100" in texts())

        // Check
        assertEquals(expected, actual)
    }
}
