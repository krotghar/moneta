package app.moneta.feature.budget.wide

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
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
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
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
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.ui.BudgetScreen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val today = LocalDate(2026, 12, 10)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)

@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class WideBudgetTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@WideBudgetTest.dispatcher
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
    private val undo = UndoHistory()
    private val shell = mutableListOf<MtShortcut>()
    private var width by mutableStateOf(1440)
    private var scene: ImageComposeScene? = null
    private var time = 0L

    private var food = CategoryId.UNCATEGORIZED
    private var home = CategoryId.UNCATEGORIZED
    private var rent = CategoryId.UNCATEGORIZED
    private var utilities = CategoryId.UNCATEGORIZED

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

    /** «Food» and the group «Home» with «Rent» and «Utilities»; the parent has no money of its own. */
    private fun seed() = await {
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        food = categories.create(foodInput)
        home = categories.create(foodInput.copy(name = "Home"))
        rent = categories.create(foodInput.copy(parentId = home, name = "Rent"))
        utilities = categories.create(foodInput.copy(parentId = home, name = "Utilities"))
    }

    private fun show(window: Int = 1440, initialAllocate: YearMonth? = null) {
        width = window
        val viewModel = BudgetViewModel(
            service, categories, accounts, operations, application.koin.get<PayeeRepository>(), settings,
            application.koin.get<RecurringOperationRepository>(), december,
        )
        val tables = BudgetTableViewModel(service, categories, undo)
        scene = ImageComposeScene(1440, 900, Density(1f), dispatcher) {
            CompositionLocalProvider(
                LocalWindowLayout provides WindowLayout(width.dp, 900.dp),
                LocalViewModelStoreOwner provides models,
                LocalNavigationEventDispatcherOwner provides navigation,
            ) {
                MonetaTheme(darkTheme = false) {
                    MtShortcutRoot {
                        MtShortcuts {
                            shell.add(it)
                            false
                        }
                        BudgetScreen(
                            viewModel, december,
                            allocateViewModel = { month -> remember(month) { AllocateViewModel(service, categories, month) } },
                            tableViewModel = { tables },
                            initialAllocate = initialAllocate,
                        )
                    }
                }
            }
        }
        frames()
    }

    private fun frames() = repeat(20) {
        dispatcher.scheduler.runCurrent()
        time += 16_000_000L
        scene?.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene!!.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun described(description: String): SemanticsNode? =
        nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true }

    private fun texts(): List<String> =
        nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    /** The envelope whose field is open. */
    private fun edited(): String? = nodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        .firstOrNull { it.startsWith("Распределено: ") }
        ?.removePrefix("Распределено: ")

    private fun click(bounds: Rect) {
        val at = Offset(bounds.center.x, bounds.center.y)
        scene!!.sendPointerEvent(PointerEventType.Move, at)
        scene!!.sendPointerEvent(PointerEventType.Press, at)
        scene!!.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    private fun click(description: String) = click(described(description)!!.boundsInWindow)

    private fun press(key: Key, code: Char? = null, ctrl: Boolean = false, shift: Boolean = false) {
        listOf(KeyEventType.KeyDown, KeyEventType.KeyUp).forEach { type ->
            scene!!.sendKeyEvent(
                KeyEvent(key, type, codePoint = code?.code ?: 0, isCtrlPressed = ctrl, isShiftPressed = shift),
            )
        }
        frames()
    }

    private fun field(): SemanticsNode? = nodes().firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Распределено: ") } == true
    }

    /** As the keyboard of a system does: a headless scene turns no key into a character of a field. */
    private fun type(text: String) {
        field()!!.config[SemanticsActions.InsertTextAtCursor].action!!.invoke(AnnotatedString(text))
        frames()
    }

    /** A character pressed on the table. */
    private fun hit(key: Key, char: Char) = press(key, char)

    private fun allocations(month: YearMonth): Map<CategoryId, Long> = await {
        budget.observeAllocations(month, month).first().associate { it.categoryId to it.amount.amountMinor }
    }

    @Test
    fun `WHEN amounts typed with Enter EXPECT every envelope row passed, groups and total skipped, the field closed at the end`() {
            // Prepare
            seed()
            show()
            val expected = mapOf(food to 100L, rent to 200L, utilities to 300L) to null

            // Do
            press(Key.Enter)
            type("1")
            press(Key.Enter)
            type("2")
            press(Key.Enter)
            type("3")
            press(Key.Enter)
            val actual = allocations(december) to edited()

            // Check
            assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
        }

    @Test
    fun `WHEN the typed amount cancelled with Esc EXPECT nothing written`() {
        // Prepare
        seed()
        show()
        val expected = emptyMap<CategoryId, Long>() to null

        // Do
        press(Key.Enter)
        type("5")
        press(Key.Escape)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the text is not an amount EXPECT the field to stay and nothing written`() {
        // Prepare
        seed()
        show()
        val expected = emptyMap<CategoryId, Long>() to "Food"

        // Do
        press(Key.Enter)
        type("abc")
        press(Key.Enter)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN a digit pressed on a group row EXPECT it neither typed nor given to the shell`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = null to emptyList<MtShortcut>()

        // Do
        hit(Key.Five, '5')
        val actual = edited() to shell.toList()

        // Check
        assertEquals<Pair<String?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN a plus typed on an envelope row EXPECT an addition with its result shown, then written`() {
        // Prepare
        seed()
        await { budget.setAllocations(listOf(AllocationChange(food, december, Money(100, AMD)))) }
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = true to mapOf(food to 600L)

        // Do
        hit(Key.Equals, '+')
        type("5")
        val shown = "1 + 5 = 6" in texts()
        press(Key.Enter)
        val actual = shown to allocations(december)

        // Check
        assertEquals<Pair<Boolean, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN a negative amount opened and entered unchanged EXPECT nothing written and no step`() {
        // Prepare
        seed()
        await { budget.setAllocations(listOf(AllocationChange(food, december, Money(-500_000, AMD)))) }
        show()
        val expected = mapOf(food to -500_000L) to null

        // Do
        press(Key.Enter)
        press(Key.Enter)
        val actual = allocations(december) to undo.notice.value

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Any?>>(expected, actual)
    }

    @Test
    fun `WHEN zero minus an amount typed EXPECT the negative amount written`() {
        // Prepare
        seed()
        await { budget.setAllocations(listOf(AllocationChange(food, december, Money(-500_000, AMD)))) }
        show()
        val expected = mapOf(food to -600_000L)

        // Do
        press(Key.Enter)
        type("0-6000")
        press(Key.Enter)
        val actual = allocations(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next month clicked with a typed amount EXPECT it in the month it was typed in`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("7")
        val expected = mapOf(food to 700L) to emptyMap<CategoryId, Long>()

        // Do
        click("Следующий месяц")
        val actual = allocations(december) to allocations(january)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN past months switched on with a typed amount EXPECT it written`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("7")
        val expected = mapOf(food to 700L) to null

        // Do
        click(nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Прошлые месяцы" } == true }.boundsInWindow)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN a bracket pressed EXPECT the month changed outside a field only`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        val expected = listOf(true, true)

        // Do
        hit(Key.RightBracket, ']')
        val inField = "Декабрь 2026" in texts()
        press(Key.Escape)
        hit(Key.RightBracket, ']')
        val outside = "Январь 2027" in texts()
        val actual = listOf(inField, outside)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed after an amount EXPECT it taken back`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("7")
        press(Key.Enter)
        press(Key.Escape)
        val expected = mapOf(food to 0L) to emptyList<MtShortcut>()

        // Do
        press(Key.Z, ctrl = true)
        // Nothing is being written: the shell's history takes it.
        await { undo.undoLast() }
        frames()
        val actual = allocations(december) to shell.filterNot { it.key == Key.Z }

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN filled as last month from the keyboard EXPECT Enter to edit at once`() {
        // Prepare
        seed()
        await { budget.setAllocations(listOf(AllocationChange(food, november, Money(300, AMD)))) }
        show()
        val expected = mapOf(food to 300L) to "Food"

        // Do
        press(Key.Tab, shift = true)
        press(Key.Enter)
        press(Key.Enter)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN overspending covered from the keyboard EXPECT the envelope brought to zero and Enter to edit at once`() {
        // Prepare
        seed()
        await {
            budget.setAllocations(
                listOf(AllocationChange(food, december, Money(-700, AMD)), AllocationChange(rent, november, Money(300, AMD))),
            )
        }
        await {
            accounts.create(
            app.moneta.core.model.account.AccountInput(
                "Card", app.moneta.core.model.account.AccountType.CARD, AMD, inBudget = true, archived = false,
                startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
            ),
            )
        }
        show()
        val expected = mapOf(food to 0L) to "Food"

        // Do
        press(Key.Tab, shift = true)
        press(Key.Tab, shift = true)
        press(Key.Enter)
        press(Key.Enter)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the group is current EXPECT its own row under it, next for the arrow and Enter`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = "Свои деньги"

        // Do
        press(Key.DirectionDown)
        press(Key.Enter)
        val actual = edited()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typing in the own money of a group EXPECT the field to stay and the amount written there`() {
        // Prepare
        seed()
        show()
        repeat(4) { press(Key.DirectionDown) }
        press(Key.Enter)
        type("5")
        // Somebody else writes while the field is open.
        await { service.setAllocated(rent, december, Money(900, AMD)) }
        frames()
        type("0")
        val expected = "Свои деньги" to mapOf(rent to 900L, home to 5_000L)

        // Do
        val open = edited()
        press(Key.Enter)
        val actual = open to allocations(december)

        // Check
        assertEquals<Pair<String?, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN the window is compact EXPECT the card opened by a click and not by the arrows`() {
        // Prepare
        seed()
        show(window = 1024)
        val expected = false to true

        // Do
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val byArrows = described("Закрыть") != null
        click("Food")
        val actual = byArrows to (described("Закрыть") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window widens with the allocation screen open EXPECT it closed for good`() {
        // Prepare
        seed()
        show(window = 400, initialAllocate = december)
        val open = "Распределить" in texts()
        val expected = true to false

        // Do
        width = 1440
        frames()
        width = 400
        frames()
        // The button of «Свободно» says the same: the screen itself shows the keypad.
        val actual = open to (described("Следующий месяц") == null)

        // Check
        assertEquals(expected, actual)
    }
}
