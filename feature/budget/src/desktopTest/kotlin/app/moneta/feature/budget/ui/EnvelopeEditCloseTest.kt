package app.moneta.feature.budget.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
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
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.testing.SwingThreadRule
import java.util.Properties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.repository.TagRepository
import app.moneta.feature.budget.state.BudgetTableViewModel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Rule
import org.koin.dsl.koinApplication

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val december = YearMonth(2026, 12)
private val today = LocalDate(2026, 12, 10)
private const val QUESTION = "Есть несохранённые правки"

/** The amount edit of an envelope on a phone: what is typed must not vanish without a word. */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class EnvelopeEditCloseTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@EnvelopeEditCloseTest.dispatcher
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
    private val budget = application.koin.get<BudgetRepository>()
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = budget,
        rates = application.koin.get(),
        expectedRecurring = NoExpectedRecurring,
        recurringPlanner = RecurringPlanner(application.koin.get(), { flowOf(today) }),
        today = { flowOf(today) },
        computeDispatcher = dispatcher,
    )
    private var scene: ImageComposeScene? = null
    private var time = 0L
    private val back = DirectNavigationEventInput()
    private var food = CategoryId.UNCATEGORIZED
    /** An operation is opened: its screen stands in place of the budget. */
    private var away by mutableStateOf(false)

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

    /** A suspend call on the scheduler the test drives: it cannot be drained, the caret of a field blinks on it for ever. */
    private fun <T> await(call: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { call() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    /** The edit of «Food», which has 1 000 ֏, with 77 typed. */
    private fun typed() {
        shown()
        activate("Food")
        activate("7")
        activate("7")
    }

    /** The month with «Food», which has 1 000 ֏; [card] — with its card open, [spent] — with an expense in it. */
    private fun shown(card: Boolean = false, spent: Boolean = false) {
        await {
            settings.setMainCurrency(AMD)
            settings.setBudgetStartMonth(october)
            food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
            val account = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 1_000_000, LocalDate(2026, 1, 1), null))
            if (spent) operations.create(OperationInput(today, OperationDetails.Expense(account, 100_00, food, null), "Lunch", emptySet()))
            budget.setAllocations(listOf(AllocationChange(food, december, Money(100_000, AMD))))
        }
        val viewModel = BudgetViewModel(
            service, categories, accounts, operations, application.koin.get<PayeeRepository>(), settings,
            application.koin.get<RecurringOperationRepository>(), { flowOf(today) }, application.koin.get<TagRepository>(), december,
        )
        scene = ImageComposeScene(400, 900, Density(1f), dispatcher) {
            CompositionLocalProvider(
                LocalWindowLayout provides WindowLayout(400.dp, 900.dp),
                LocalViewModelStoreOwner provides models,
                LocalNavigationEventDispatcherOwner provides navigation,
            ) {
                MonetaTheme(darkTheme = false) {
                    val saved = rememberSaveableStateHolder()
                    if (!away) saved.SaveableStateProvider("budget") { BudgetScreen(
                        viewModel, december,
                        allocateViewModel = { month -> remember(month) { AllocateViewModel(service, categories, month) } },
                        tableViewModel = { remember { BudgetTableViewModel(service, categories, UndoHistory()) } },
                        initialSheet = BudgetSheet.Envelope(food).takeIf { card },
                        onOpenOperation = { away = true },
                    ) }
                }
            }
        }
        navigation.navigationEventDispatcher.addInput(back)
        frames()
    }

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

    /**
     * The button that says [text] pressed as a screen reader presses it: no pointer and no move of the focus, so an open
     * field learns of it from the screen alone.
     */
    private fun activate(text: String) {
        fun says(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true || node.children.any(::says)
        nodes().last { SemanticsActions.OnClick in it.config && says(it) }.config[SemanticsActions.OnClick].action!!.invoke()
        frames()
    }

    private fun goBack() {
        back.backCompleted()
        frames()
    }

    private fun pullDown() {
        scene!!.sendPointerEvent(PointerEventType.Press, Offset(200f, 320f))
        (1..10).forEach {
            time += 16_000_000L
            scene!!.sendPointerEvent(PointerEventType.Move, Offset(200f, 320f + it * 50), timeMillis = time / 1_000_000)
            scene!!.render(time)
        }
        scene!!.sendPointerEvent(PointerEventType.Release, Offset(200f, 820f), timeMillis = time / 1_000_000)
        frames()
    }

    private fun tapAbove() {
        listOf(PointerEventType.Press, PointerEventType.Release).forEach { scene!!.sendPointerEvent(it, Offset(200f, 100f)) }
        frames()
    }

    /** The key of the keypad known by its description. */
    private fun press(description: String) {
        nodes().last { SemanticsActions.OnClick in it.config && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true }
            .config[SemanticsActions.OnClick].action!!.invoke()
        frames()
    }

    private fun allocated(): Long? = await { budget.observeAllocations(december, december).first().firstOrNull { it.categoryId == food }?.amount?.amountMinor }

    /** What was typed is on the screen or in the budget. */
    private fun kept(): Boolean = texts().any { it == "77" } || allocated() == 7_700L

    @Test
    fun `WHEN the amount is typed EXPECT it shown and nothing written yet`() {
        // Prepare
        typed()
        val expected = true to 100_000L

        // Do
        frames()
        val actual = kept() to allocated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet is pulled down over a typed amount EXPECT the amount kept`() {
        // Prepare
        typed()
        val expected = true

        // Do
        pullDown()
        val actual = kept()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN back is pressed over a typed amount EXPECT the amount kept`() {
        // Prepare
        typed()
        val expected = true

        // Do
        goBack()
        val actual = kept()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN details are opened from the edit and closed EXPECT the typed amount kept`() {
        // Prepare
        typed()
        val expected = Triple(true, false, true)

        // Do
        activate("Доступно после правки")
        val opened = texts().contains("Осталось с ноября")
        goBack()
        val actual = Triple(opened, texts().contains("Осталось с ноября"), kept())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a move is opened from the edit and closed EXPECT the typed amount kept`() {
        // Prepare
        typed()
        activate("Доступно после правки")
        val expected = Triple(true, false, true)

        // Do
        activate(MOVE_TO_ENVELOPE)
        activate("Свободные")
        goBack()
        val card = texts().contains("Осталось с ноября")
        val move = texts().contains("Сумма перевода")
        goBack()
        val actual = Triple(card, move, kept())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a move is saved over the edit EXPECT both sheets closed`() {
        // Prepare
        typed()
        activate("Доступно после правки")
        activate(MOVE_TO_ENVELOPE)
        activate("Свободные")
        activate("5")
        val expected = listOf(false, false, false, false) to 99_500L

        // Do
        press("Перевести")
        frames()
        val shown = texts()
        val actual = listOf("Сумма перевода", "Доступно после правки", "Осталось с ноября", QUESTION).map { it in shown } to allocated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is opened from the card over the edit and left EXPECT the card over the typed amount`() {
        // Prepare
        shown(spent = true)
        activate("Food")
        activate("7")
        activate("7")
        activate("Доступно после правки")
        val expected = listOf(true, true, true)

        // Do
        activate(texts().first { "Lunch" in it })
        val left = away
        away = false
        frames()
        val card = texts().contains("Осталось с ноября")
        goBack()
        val actual = listOf(left, card, kept())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card is opened from the edit EXPECT every action but the change of the amount`() {
        // Prepare
        typed()
        val expected = listOf(true, false)

        // Do
        activate("Доступно после правки")
        val actual = listOf(MOVE_TO_ENVELOPE, "Изменить сумму").map { it in texts() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped above the sheet with a typed amount EXPECT the amount kept`() {
        // Prepare
        typed()
        val expected = true

        // Do
        tapAbove()
        val actual = kept()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is typed in the allocation screen and back is pressed at once EXPECT it written`() {
        // Prepare
        typed()
        goBack()
        activate("Не сохранять")
        activate("Распределить")
        val expected = 8_800L

        // Do
        activate("8")
        activate("8")
        goBack()
        val actual = allocated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN back is pressed over a typed amount and the answer is to stay EXPECT the sheet as it was`() {
        // Prepare
        typed()
        val expected = Triple(true, false, 100_000L)

        // Do
        goBack()
        activate("Остаться")
        val actual = Triple(kept(), QUESTION in texts(), allocated())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN back is pressed over a typed amount and the answer is not to save EXPECT the sheet closed and nothing written`() {
        // Prepare
        typed()
        val expected = Triple(false, false, 100_000L)

        // Do
        goBack()
        activate("Не сохранять")
        val actual = Triple(kept(), QUESTION in texts(), allocated())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet is pulled down over a typed amount EXPECT the question over the sheet`() {
        // Prepare
        typed()
        val expected = true to true

        // Do
        pullDown()
        val actual = (QUESTION in texts()) to texts().contains("Доступно после правки")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped above the sheet with a typed amount EXPECT the question over the sheet`() {
        // Prepare
        typed()
        val expected = true to true

        // Do
        tapAbove()
        val actual = (QUESTION in texts()) to texts().contains("Доступно после правки")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount is typed back and the sheet is dismissed EXPECT it closed without a question`() {
        // Prepare
        typed()
        activate(texts().first { it.startsWith("как было") })
        val expected = false to false

        // Do
        goBack()
        val actual = (QUESTION in texts()) to texts().contains("Доступно после правки")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a move with a typed amount is dismissed EXPECT the question`() {
        // Prepare
        shown(card = true)
        activate(MOVE_TO_ENVELOPE)
        activate("Свободные")
        val expected = true to true

        // Do
        activate("5")
        goBack()
        val actual = (QUESTION in texts()) to texts().contains("Сумма перевода")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a move opened from a card is saved EXPECT both sheets closed and the money moved`() {
        // Prepare
        shown(card = true)
        activate(MOVE_TO_ENVELOPE)
        activate("Свободные")
        activate("5")
        val expected = Triple(false, false, 99_500L)

        // Do
        press("Перевести")
        frames()
        val actual = Triple(texts().contains("Сумма перевода"), texts().contains("Осталось с ноября"), allocated())

        // Check
        assertEquals(expected, actual)
    }
}
