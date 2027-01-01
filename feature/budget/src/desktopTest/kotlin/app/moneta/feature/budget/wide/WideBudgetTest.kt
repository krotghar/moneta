package app.moneta.feature.budget.wide

import androidx.compose.ui.input.pointer.PointerType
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
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.text.overspentTitle
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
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
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.ui.BudgetScreen
import app.moneta.feature.budget.ui.coverAllText
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val today = LocalDate(2026, 12, 10)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)

@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class WideBudgetTest {
    @get:Rule
    val swing = SwingThreadRule()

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
    private var shellUndoes = false
    private val openedTables = mutableListOf<Pair<CategoryId, YearMonth>>()
    private val openedOperations = mutableListOf<OperationId>()

    /** Stands still unless a test moves it: the pause between two actions on money never ends by itself. */
    private val clock = TestTimeSource()
    private val shell = mutableListOf<MtShortcut>()
    private var width by mutableStateOf(1440)
    private var scene: ImageComposeScene? = null
    private lateinit var shown: BudgetViewModel
    private var time = 0L

    /** «Back», as Esc is in the window of the app: a headless scene has no window to say it. */
    private val back = DirectNavigationEventInput()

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
        navigation.navigationEventDispatcher.addInput(back)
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
            application.koin.get<RecurringOperationRepository>(), { flowOf(today) }, application.koin.get(), december,
        )
        val tables = BudgetTableViewModel(service, categories, undo)
        shown = viewModel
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
                            // As the app's shell does with the Ctrl+Z nobody below took.
                            if (shellUndoes && it.command && it.key == Key.Z) {
                                CoroutineScope(dispatcher).launch { undo.undoLast() }
                            }
                            false
                        }
                        BudgetScreen(
                            viewModel, december,
                            allocateViewModel = { month -> remember(month) { AllocateViewModel(service, categories, month) } },
                            tableViewModel = { tables },
                            initialAllocate = initialAllocate,
                            timeSource = clock,
                            onOpenOperations = { category, month -> openedTables += category to month },
                            onOpenOperation = { openedOperations += it },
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

    /** Keys that arrive before the chosen month does: nothing runs between them. */
    private fun tap(key: Key, char: Char? = null, ctrl: Boolean = false, shift: Boolean = false) {
        listOf(KeyEventType.KeyDown, KeyEventType.KeyUp).forEach { type ->
            scene!!.sendKeyEvent(KeyEvent(key, type, codePoint = char?.code ?: 0, isCtrlPressed = ctrl, isShiftPressed = shift))
        }
    }

    /** A press and a release with nothing run between them and what follows. */
    private fun tapAt(at: Offset) {
        scene!!.sendPointerEvent(PointerEventType.Move, at)
        scene!!.sendPointerEvent(PointerEventType.Press, at)
        scene!!.sendPointerEvent(PointerEventType.Release, at)
    }

    /** The cell of «Распределено» of the row [name]: under the heading of the column, which is the leftmost of its texts. */
    private fun cell(name: String): Rect {
        val heading = nodes()
            .filter { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Распределено" } == true }
            .minBy { it.boundsInWindow.left }.boundsInWindow
        val row = described(name)!!.boundsInWindow
        return Rect(heading.left, row.top, heading.right, row.bottom)
    }

    private fun tapDigits(digits: String) = digits.forEach { digit ->
        val keys = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
        tap(keys[digit - '0'], digit)
    }

    private fun label(text: String): SemanticsNode? =
        nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }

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

    private fun clickText(text: String) = click(label(text)!!.boundsInWindow)

    private fun rightClick(description: String) {
        val bounds = described(description)!!.boundsInWindow
        val at = Offset(bounds.center.x, bounds.center.y)
        scene!!.sendPointerEvent(PointerEventType.Move, at)
        scene!!.sendPointerEvent(
            PointerEventType.Press, at, buttons = PointerButtons(isSecondaryPressed = true), button = PointerButton.Secondary,
        )
        scene!!.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Secondary)
        frames()
    }

    private fun allocate(month: YearMonth, category: CategoryId, amount: Long) =
        await { budget.setAllocations(listOf(AllocationChange(category, month, Money(amount, AMD)))) }

    private fun money(): AccountId = await {
        accounts.create(
            AccountInput(
                "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
                startBalanceMinor = 1_000_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
            ),
        )
    }

    private fun spend(account: AccountId, date: LocalDate, amount: Long) = await {
        operations.create(OperationInput(date, OperationDetails.Expense(account, amount, food, null), null, emptySet()))
    }

    /** Opens the card of «Food», presses [action] and takes it back: what «Food» had after each. */
    private fun quick(action: String): Pair<Long?, Long?> {
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        clickText(action)
        val written = allocations(december)[food]
        await { undo.undoLast() }
        frames()
        return written to allocations(december)[food]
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
        val expected = listOf(MtShortcut(Key.Z, command = true))

        // Do
        // Nothing is being written: the combination is the shell's, its history takes it.
        press(Key.Z, ctrl = true)
        val actual = shell.toList()

        // Check
        assertEquals<List<MtShortcut>>(expected, actual)
    }

    @Test
    fun `WHEN filled as last month from the keyboard EXPECT Enter to edit at once`() {
        // Prepare
        seed()
        money()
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
            AccountInput(
                "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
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
    fun `WHEN the group is current EXPECT the arrow to go to its first subcategory`() {
        // Prepare
        seed()
        show()
        repeat(3) { press(Key.DirectionDown) }
        val expected = "Rent"

        // Do
        press(Key.DirectionDown)
        press(Key.Enter)
        val actual = edited()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a group has no money of its own EXPECT its field shown and no line of it until it has`() {
        // Prepare
        seed()
        allocate(december, rent, 20_000)
        show()
        click("Home")
        val line = "Распределено на группу"
        val expected = Triple(false, true, true)

        // Do
        val without = line in texts()
        val field = ownField() != null
        allocate(december, home, 10_000)
        frames()
        val actual = Triple(without, field, line in texts())

        // Check
        assertEquals(expected, actual)
    }

    private fun ownField(): SemanticsNode? = nodes().firstOrNull {
        it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Распределено") && SemanticsActions.SetText in it.config
    }

    private fun type(field: SemanticsNode, text: String) {
        field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
        frames()
    }

    /** Clicks the field of «Home», 100 of its own, and types [text] there; returns the field as it was clicked. */
    private fun typeOwn(text: String): SemanticsNode {
        seed()
        shellUndoes = true
        allocate(december, home, 10_000)
        show()
        click("Home")
        click(ownField()!!.boundsInWindow)
        val field = ownField()!!
        type(field, text)
        return field
    }

    @Test
    fun `WHEN Enter pressed in the group's own amount EXPECT it written and one step back`() {
        // Prepare
        val focused = typeOwn("300").config.getOrNull(SemanticsProperties.Focused)
        val expected = Triple(true, 30_000L, 10_000L)

        // Do
        press(Key.Enter)
        val written = allocations(december)[home]
        press(Key.Z, ctrl = true)
        val actual = Triple(focused, written, allocations(december)[home])

        // Check
        assertEquals<Triple<Boolean?, Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN the card or the month is left with the group's own amount typed EXPECT it written to its month`() {
        // Prepare
        typeOwn("300")
        val expected = listOf(30_000L, 40_000L, null)

        // Do
        click("Food")
        val byRow = allocations(december)[home]
        click("Home")
        click(ownField()!!.boundsInWindow)
        type(ownField()!!, "+100")
        shown.showNextMonth()
        frames()
        val actual = listOf(byRow, allocations(december)[home], allocations(january)[home])

        // Check
        assertEquals<List<Long?>>(expected, actual)
    }

    @Test
    fun `WHEN Esc pressed in the group's own amount EXPECT nothing written and the card open`() {
        // Prepare
        typeOwn("300")
        val expected = Triple(10_000L, true, false)

        // Do
        press(Key.Escape)
        val open = ownField() != null
        click("Food")
        val actual = Triple(allocations(december)[home], open, ownField() != null)

        // Check
        assertEquals<Triple<Long?, Boolean, Boolean>>(expected, actual)
    }

    private fun goBack() {
        back.backCompleted()
        frames()
    }

    private fun named(description: String): SemanticsNode? = nodes().firstOrNull {
        it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(description) && SemanticsActions.SetText in it.config
    }

    @Test
    fun `WHEN money is taken for a group with its amount typed EXPECT both the typed amount and the move`() {
        // Prepare
        seed()
        money()
        allocate(december, home, 10_000)
        allocate(december, food, 5_000)
        show()
        click("Home")
        click(ownField()!!.boundsInWindow)
        type(ownField()!!, "300")
        activate("Взять из другого конверта")
        type(named("Сколько взять")!!, "50")
        val expected = 35_000L to 0L

        // Do
        activate("Откуда…")
        activate("Food")
        val actual = allocations(december)[home] to allocations(december)[food]

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN covering is asked with the amount of a group typed EXPECT it written over the amount it was offered for`() {
        // Prepare
        val account = money()
        seed()
        await { operations.create(OperationInput(today, OperationDetails.Expense(account, 20_000, home, null), null, emptySet())) }
        allocate(december, home, 10_000)
        show()
        click("Home")
        click(ownField()!!.boundsInWindow)
        type(ownField()!!, "+100")
        val expected = 20_000L

        // Do
        activate("Покрыть из Свободных")
        val actual = allocations(december)[home]

        // Check
        assertEquals<Long?>(expected, actual)
    }

    @Test
    fun `WHEN back with the block of a move open EXPECT the block closed first and the card after it`() {
        // Prepare
        seed()
        money()
        show()
        click("Food")
        activate("Взять из другого конверта")
        val expected = Triple(false, true, false)

        // Do
        goBack()
        val block = named("Сколько взять") != null
        val card = label("Взять из другого конверта") != null
        goBack()
        val actual = Triple(block, card, label("Взять из другого конверта") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation of a card is clicked EXPECT it opened`() {
        // Prepare
        seed()
        spend(money(), LocalDate(2026, 12, 3), 100)
        show()
        click("Food")
        val expected = 1

        // Do
        clickText("3 дек")
        val actual = openedOperations.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month is taken from the list over an open cell EXPECT the typed amount written to its month`() {
        // Prepare
        seed()
        money()
        allocate(november, food, 100)
        show()
        press(Key.Enter)
        val cell = nodes().first {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Распределено: Food") == true &&
                SemanticsActions.SetText in it.config
        }
        type(cell, "300")
        val expected = Triple(30_000L, 100L, november)

        // Do
        clickText("Декабрь 2026")
        clickText("Ноябрь 2026")
        val actual = Triple(allocations(december)[food], allocations(november)[food], shown.selectedMonth.value)

        // Check
        assertEquals<Triple<Long?, Long?, YearMonth>>(expected, actual)
    }

    @Test
    fun `WHEN more is allocated than there is and amounts are to be reduced EXPECT a cell opened`() {
        // Prepare
        seed()
        allocate(december, food, 500)
        show()
        val expected = "Food"

        // Do
        clickText("Уменьшить суммы")
        val actual = edited()

        // Check
        assertEquals<String?>(expected, actual)
    }

    @Test
    fun `WHEN an envelope has many operations EXPECT the card to scroll to the oldest at once`() {
        // Prepare
        seed()
        val account = money()
        (1..9).forEach { day -> repeat(5) { spend(account, LocalDate(2026, 12, day), 10_000L * day + it * 100) } }
        show()
        click("Food")
        val oldest = "1 дек"
        val expected = false to true

        // Do
        val before = oldest in texts()
        scene!!.sendPointerEvent(PointerEventType.Scroll, Offset(1_300f, 700f), scrollDelta = Offset(0f, 2_000f))
        frames()
        val actual = before to (oldest in texts())

        // Check
        assertEquals(expected, actual)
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

    @Test
    fun `WHEN month changed and an amount typed before it came EXPECT all of it in the new month`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = Triple(mapOf(food to 4_500_000L), emptyMap<CategoryId, Long>(), "Rent")

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("45000")
        tap(Key.Enter)
        frames()
        val actual = Triple(allocations(january), allocations(december), edited())

        // Check
        assertEquals<Triple<Map<CategoryId, Long>, Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN typing goes on after the new month is asked but not shown EXPECT the field opened with all of it there`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = Triple(mapOf(food to 4_500_000L), emptyMap<CategoryId, Long>(), "Food")

        // Do
        tap(Key.RightBracket, ']')
        scene!!.render(time)
        tapDigits("45")
        scene!!.render(time)
        tapDigits("000")
        frames()
        val open = edited()
        press(Key.Enter)
        val actual = Triple(allocations(january), allocations(december), open)

        // Check
        assertEquals<Triple<Map<CategoryId, Long>, Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN two amounts finished before the month came EXPECT each in its row of the new month`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = mapOf(food to 500L, rent to 700L) to emptyMap<CategoryId, Long>()

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5")
        tap(Key.Enter)
        tapDigits("7")
        tap(Key.Enter)
        frames()
        val actual = allocations(january) to allocations(december)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN Esc pressed before the month came EXPECT what was typed dropped`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = Triple(emptyMap<CategoryId, Long>(), emptyMap<CategoryId, Long>(), null)

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5")
        tap(Key.Escape)
        frames()
        val actual = Triple(allocations(january), allocations(december), edited())

        // Check
        assertEquals<Triple<Map<CategoryId, Long>, Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN covering clicked in the card EXPECT the shown amount added and one step back`() {
        // Prepare
        seed()
        money()
        allocate(december, food, -700)
        val expected = 0L to -700L

        // Do
        val actual = quick("Покрыть из Свободных")

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN as last month clicked in the card EXPECT that amount set and one step back`() {
        // Prepare
        seed()
        money()
        allocate(november, food, 30_000)
        allocate(december, food, 10_000)
        val expected = 30_000L to 10_000L

        // Do
        val actual = quick("Как в ноябре")

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN spent last month clicked in the card EXPECT that amount set and one step back`() {
        // Prepare
        seed()
        spend(money(), LocalDate(2026, 11, 5), 50_000)
        allocate(november, food, 30_000)
        allocate(december, food, 10_000)
        val expected = 50_000L to 10_000L

        // Do
        val actual = quick("Потрачено в ноябре")

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN usual spending clicked in the card EXPECT the average set and one step back`() {
        // Prepare
        seed()
        val account = money()
        spend(account, LocalDate(2026, 10, 5), 20_000)
        spend(account, LocalDate(2026, 11, 5), 40_000)
        allocate(december, food, 10_000)
        val expected = 30_000L to 10_000L

        // Do
        val actual = quick("Сколько обычно тратим")

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN returning the rest clicked in the card EXPECT it taken off and one step back`() {
        // Prepare
        seed()
        money()
        allocate(december, food, 10_000)
        val expected = 0L to 10_000L

        // Do
        val actual = quick("Вернуть остаток в Свободные")

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN closing the minus of free money clicked in the card EXPECT it taken off and one step back`() {
        // Prepare
        seed()
        allocate(december, food, 10_000)
        val expected = 0L to 10_000L

        // Do
        val actual = quick("Закрыть минус Свободных")

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN the table is asked from the card of an envelope EXPECT its category and the month shown`() {
        // Prepare
        seed()
        spend(money(), LocalDate(2026, 12, 3), 100)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = listOf(food to december)

        // Do
        clickText("Открыть таблицей")
        val actual = openedTables

        // Check
        assertEquals<List<Pair<CategoryId, YearMonth>>>(expected, actual)
    }

    @Test
    fun `WHEN the table is asked from the card of a group EXPECT the group`() {
        // Prepare
        seed()
        val account = money()
        await { operations.create(OperationInput(LocalDate(2026, 12, 3), OperationDetails.Expense(account, 100, rent, null), null, emptySet())) }
        show()
        click("Home")
        val expected = listOf(home to december)

        // Do
        clickText("Открыть таблицей")
        val actual = openedTables

        // Check
        assertEquals<List<Pair<CategoryId, YearMonth>>>(expected, actual)
    }

    @Test
    fun `WHEN nothing chosen EXPECT the card of free money, and no old actions on an envelope card`() {
        // Prepare
        seed()
        show()
        val free = label("Свободно") != null
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = true to emptyList<String>()

        // Do
        val actual = free to texts().filter { it.startsWith("Изменить сумму") || it == "Перевести" || it.startsWith("Покрыть из конверта") }

        // Check
        assertEquals<Pair<Boolean, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN moved through the card EXPECT the sum of both kept and one step back`() {
        // Prepare
        seed()
        money()
        allocate(december, food, 10_000)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        clickText("Перевести в другой конверт")
        clickText("Куда…")
        val expected = mapOf(food to 0L, rent to 10_000L) to mapOf(food to 10_000L, rent to 0L)

        // Do
        clickText("Rent")
        val moved = allocations(december)
        await { undo.undoLast() }
        val actual = moved to allocations(december)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN one end changed after a move from the card EXPECT undo to write nothing and say so`() {
        // Prepare
        seed()
        money()
        allocate(december, food, 10_000)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        clickText("Перевести в другой конверт")
        clickText("Куда…")
        clickText("Rent")
        await { service.setAllocated(rent, december, Money(900, AMD)) }
        val expected = mapOf(food to 0L, rent to 900L) to "Не вернуть: конверт с тех пор изменили"

        // Do
        await { undo.undoLast() }
        val actual = allocations(december) to undo.notice.value?.text

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN taking asked from the menu of a row EXPECT the block of the card opened and the minus covered`() {
        // Prepare
        seed()
        money()
        allocate(december, food, -700)
        allocate(december, rent, 5_000)
        show()
        rightClick("Food")
        clickText("Взять из другого конверта…")
        val expected = mapOf(food to 0L, rent to 4_300L)

        // Do
        clickText("Откуда…")
        clickText("Rent")
        val actual = allocations(december)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN changing the amount chosen in the menu of a row EXPECT its field opened`() {
        // Prepare
        seed()
        show()
        rightClick("Rent")
        val expected = "Rent"

        // Do
        clickText("Изменить сумму")
        val actual = edited()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit pressed on an envelope row EXPECT its field opened with it and nothing given to the shell`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = "Food" to emptyList<MtShortcut>()

        // Do
        hit(Key.Five, '5')
        val actual = edited() to shell.toList()

        // Check
        assertEquals<Pair<String?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN another card opened from a card EXPECT the keys still the table's`() {
        // Prepare
        seed()
        show()
        repeat(3) { press(Key.DirectionDown) }
        clickText("Rent")
        val expected = "Rent" to emptyList<MtShortcut>()

        // Do
        press(Key.DirectionDown)
        hit(Key.Five, '5')
        val actual = edited() to shell.toList()

        // Check
        assertEquals<Pair<String?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN the rest of an archived envelope returned from its card EXPECT this and later months cleared and one step back`() {
        // Prepare
        seed()
        money()
        allocate(december, food, 10_000)
        allocate(january, food, 700)
        await { categories.update(food, foodInput.copy(archived = true)) }
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = Triple(1, 0L to 0L, 10_000L to 700L)
        val offered = texts().count { it == "Вернуть остаток в Свободные" }

        // Do
        clickText("Вернуть остаток в Свободные")
        val returned = allocations(december)[food] to allocations(january)[food]
        await { undo.undoLast() }
        val actual = Triple(offered, returned, allocations(december)[food] to allocations(january)[food])

        // Check
        assertEquals<Triple<Int, Pair<Long?, Long?>, Pair<Long?, Long?>>>(expected, actual)
    }

    @Test
    fun `WHEN all covered from the card of overspending EXPECT every envelope brought to zero and one step back`() {
        // Prepare
        seed()
        money()
        allocate(december, food, -700)
        allocate(december, rent, -300)
        show()
        clickText(overspentTitle(2, Money(1_000, AMD)))
        val expected = mapOf(food to 0L, rent to 0L) to mapOf(food to -700L, rent to -300L)

        // Do
        clickText(coverAllText(Money(1_000, AMD)))
        val covered = allocations(december)
        await { undo.undoLast() }
        val actual = covered to allocations(december)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN cover pressed with an amount in an open field EXPECT it written first and the plan made with it`() {
        // Prepare
        seed()
        money()
        allocate(december, food, -700)
        allocate(december, rent, -300)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.Enter)
        type("100")
        val expected = listOf(
            mapOf(food to 10_000L, rent to 0L),
            mapOf(food to 10_000L, rent to -300L),
            mapOf(food to -700L, rent to -300L),
        )

        // Do
        activate("Покрыть")
        val covered = allocations(december)
        await { undo.undoLast() }
        val once = allocations(december)
        await { undo.undoLast() }
        val actual = listOf(covered, once, allocations(december))

        // Check
        assertEquals<List<Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN a quick amount of the card pressed with another in its open field EXPECT the card's kept and the typed one a step back`() {
        // Prepare
        seed()
        money()
        allocate(november, food, 30_000)
        allocate(december, food, 100)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.Enter)
        type("100")
        val expected = listOf<Long?>(30_000, 10_000, 100)

        // Do
        activate("Как в ноябре")
        val written = allocations(december)[food]
        await { undo.undoLast() }
        val once = allocations(december)[food]
        await { undo.undoLast() }
        val actual = listOf(written, once, allocations(december)[food])

        // Check
        assertEquals<List<Long?>>(expected, actual)
    }

    @Test
    fun `WHEN a quick amount chosen in the menu of a row EXPECT it written and one step back`() {
        // Prepare
        seed()
        money()
        allocate(november, food, 30_000)
        allocate(december, food, 10_000)
        show()
        rightClick("Food")
        val expected = 30_000L to 10_000L

        // Do
        // The card beside has the same action: the menu is the window opened last.
        click(nodes().last { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Как в ноябре" } == true }.boundsInWindow)
        val written = allocations(december)[food]
        await { undo.undoLast() }
        val actual = written to allocations(december)[food]

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN the edited column disappears as the window widens EXPECT the addition written once and one step back`() {
        // Prepare
        seed()
        allocate(december, food, 10_000)
        show(window = 1300)
        clickText("Прошлые месяцы")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.Enter)
        type("+5000")
        val open = edited()
        val expected = Triple("Food" to null, mapOf(food to 510_000L) to emptyMap<CategoryId, Long>(), mapOf(food to 10_000L))

        // Do
        width = 1440
        frames()
        val written = allocations(december) to allocations(january)
        val left = edited()
        await { undo.undoLast() }
        val actual = Triple(open to left, written, allocations(december))

        // Check
        assertEquals<Triple<Pair<String?, String?>, Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN a quick amount clicked twice in one spot EXPECT one amount written`() {
        // Prepare
        seed()
        val account = money()
        spend(account, LocalDate(2026, 11, 5), 50_000)
        allocate(november, food, 30_000)
        allocate(december, food, 10_000)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val spot = label("Как в ноябре")!!.boundsInWindow
        val expected = 30_000L to 10_000L

        // Do
        click(spot)
        click(spot)
        val written = allocations(december)[food]
        await { undo.undoLast() }
        val actual = written to allocations(december)[food]

        // Check
        assertEquals<Pair<Long?, Long?>>(expected, actual)
    }

    @Test
    fun `WHEN covering clicked twice before the month is counted again EXPECT it added once`() {
        // Prepare
        seed()
        money()
        allocate(december, food, -700)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val spot = label("Покрыть из Свободных")!!.boundsInWindow.center
        val expected = 0L

        // Do
        tapAt(spot)
        tapAt(spot)
        frames()
        val actual = allocations(december)[food]

        // Check
        assertEquals<Long?>(expected, actual)
    }

    @Test
    fun `WHEN a rejected amount left by a click on another cell EXPECT it told as not written`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("45,000")
        val expected = emptyMap<CategoryId, Long>() to true

        // Do
        click(cell("Rent"))
        val actual = allocations(december) to ("Не записано: 45,000 \u2014 Food" in texts())

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN arrow pressed between two amounts before the month came EXPECT each in its row`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = mapOf(food to 4_500_000L, rent to 300_000L) to emptyMap<CategoryId, Long>()

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("45000")
        tap(Key.DirectionDown)
        tapDigits("3000")
        tap(Key.Enter)
        frames()
        val actual = allocations(january) to allocations(december)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN another row clicked between two amounts before the month came EXPECT each in its row`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val other = cell("Utilities").center
        val expected = mapOf(food to 500L, utilities to 700L) to emptyMap<CategoryId, Long>()

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5")
        tapAt(other)
        tapDigits("7")
        tap(Key.Enter)
        frames()
        val actual = allocations(january) to allocations(december)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed while an amount waits for its month EXPECT it dropped and nothing else undone`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("20000")
        press(Key.Enter)
        press(Key.Escape)
        // Up from «Rent»: the group, then «Food».
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        shell.clear()
        val expected = Triple(mapOf(food to 2_000_000L), emptyMap<CategoryId, Long>(), emptyList<MtShortcut>())

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5000")
        tap(Key.Enter)
        tap(Key.Z, ctrl = true)
        frames()
        val actual = Triple(allocations(december), allocations(january), shell.filter { it.key == Key.Z })

        // Check
        assertEquals<Triple<Map<CategoryId, Long>, Map<CategoryId, Long>, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN an amount before the month came is not one EXPECT the ones after it told as not written`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = emptyMap<CategoryId, Long>() to true

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("45")
        tap(Key.Comma, ',')
        tapDigits("000")
        tap(Key.Enter)
        tapDigits("3000")
        tap(Key.Enter)
        frames()
        val actual = allocations(january) to ("Не записано: 3000 \u2014 Rent" in texts())

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN the window narrows before the month came EXPECT the typed amount told as not written`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = emptyMap<CategoryId, Long>() to true

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5000")
        tap(Key.Enter)
        width = 400
        scene!!.render(time)
        frames()
        width = 1440
        frames()
        val actual = allocations(january) to ("Не записано: 5000 \u2014 Food" in texts())

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN the pause after an action passed EXPECT the next one taken`() {
        // Prepare
        seed()
        val account = money()
        spend(account, LocalDate(2026, 11, 5), 50_000)
        allocate(november, food, 30_000)
        allocate(december, food, 10_000)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        clickText("Как в ноябре")
        val expected = 50_000L

        // Do
        clock += 500.milliseconds
        clickText("Потрачено в ноябре")
        val actual = allocations(december)[food]

        // Check
        assertEquals<Long?>(expected, actual)
    }

    @Test
    fun `WHEN the amount changed after the card offered an addition EXPECT nothing written and a message`() {
        // Prepare
        seed()
        money()
        allocate(december, food, -700)
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val spot = label("Покрыть из Свободных")!!.boundsInWindow.center
        await { service.setAllocated(food, december, Money(-300, AMD)) }
        val expected = -300L to true

        // Do
        tapAt(spot)
        frames()
        val actual = allocations(december)[food] to ("Не получилось: Суммы изменились, повторите" in texts())

        // Check
        assertEquals<Pair<Long?, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN a rejected amount cancelled with Esc EXPECT no message`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("45,000")
        press(Key.Enter)
        val expected = null to emptyList<String>()

        // Do
        press(Key.Escape)
        val actual = edited() to texts().filter { it.startsWith("Не записано") }

        // Check
        assertEquals<Pair<String?, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN the table goes away with a rejected amount in a field EXPECT it told on the way back`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("45,000")
        val expected = true

        // Do
        width = 400
        frames()
        width = 1440
        frames()
        val actual = "Не записано: 45,000 \u2014 Food" in texts()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the column goes before the month came EXPECT the open amount told as not written`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val chip = label("Прошлые месяцы")!!.boundsInWindow.center
        val expected = emptyMap<CategoryId, Long>() to true

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("45000")
        tapAt(chip)
        frames()
        val actual = allocations(january) to ("Не записано: 45000 \u2014 Food" in texts())

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN filled and then covered from the keyboard at once EXPECT both done`() {
        // Prepare
        seed()
        money()
        allocate(november, rent, 300)
        allocate(december, food, -700)
        show()
        val expected = mapOf(food to 0L, rent to 300L)

        // Do
        press(Key.Tab, shift = true)
        press(Key.Enter)
        press(Key.Tab, shift = true)
        press(Key.Enter)
        val actual = allocations(december)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN a menu asked on a row with nothing to offer EXPECT none to appear in another month`() {
        // Prepare
        seed()
        // Money in October, spent in November: only October has something to do with the envelope.
        spend(money(), LocalDate(2026, 11, 5), 500)
        allocate(october, food, 500)
        await { categories.update(food, foodInput.copy(archived = true)) }
        show(window = 1300)
        clickText("Прошлые месяцы")
        rightClick("Food")
        val expected = false to false

        // Do
        val atOnce = label("Изменить сумму") != null
        press(Key.LeftBracket, '[')
        press(Key.LeftBracket, '[')
        val actual = atOnce to (label("Изменить сумму") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc drops what waits for its month EXPECT its release taken too`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        tap(Key.RightBracket, ']')
        tapDigits("5")
        val expected = true to true

        // Do
        val actual = scene!!.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown)) to
            scene!!.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyUp))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month changes under an open field EXPECT the amount in the month the field was opened in`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("7")
        val expected = mapOf(food to 700L) to emptyMap<CategoryId, Long>()

        // Do
        // No click and no focus lost: only the model turns the page.
        shown.showNextMonth()
        frames()
        press(Key.Enter)
        val actual = allocations(december) to allocations(january)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN the amount changed under a field entered untouched EXPECT the new amount kept and no step`() {
        // Prepare
        seed()
        allocate(december, food, 100)
        show()
        press(Key.Enter)
        await { service.setAllocated(food, december, Money(900, AMD)) }
        frames()
        val expected = mapOf(food to 900L) to null

        // Do
        press(Key.Enter)
        val actual = allocations(december) to undo.notice.value

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Any?>>(expected, actual)
    }

    @Test
    fun `WHEN a cell of a subcategory clicked twice in one spot EXPECT that envelope written`() {
        // Prepare
        seed()
        show()
        val spot = cell("Rent").center
        val expected = mapOf(rent to 500L)

        // Do
        click(Rect(spot, spot))
        click(Rect(spot, spot))
        type("5")
        press(Key.Enter)
        val actual = allocations(december)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN the pointer rests on an amount EXPECT it in full in the hint`() {
        // Prepare
        seed()
        allocate(december, rent, 1_234_500)
        show()
        val shownAmount = AllocateEditor.plain(Money(1_234_500, AMD))
        val expected = false to true

        // Do
        val before = shownAmount in texts()
        scene!!.sendPointerEvent(PointerEventType.Move, cell("Rent").center)
        frames()
        dispatcher.scheduler.advanceTimeBy(1_000)
        frames()
        val actual = before to (shownAmount in texts())

        // Check
        assertEquals(expected, actual)
    }

    /** «Food», archived and spent to the last dram in December: January has no row for it. */
    private fun goneInJanuary() {
        seed()
        allocate(december, food, 500)
        spend(money(), LocalDate(2026, 12, 5), 500)
        await { categories.update(food, foodInput.copy(archived = true)) }
    }

    @Test
    fun `WHEN the current row is gone EXPECT a digit dropped and Enter only moving to the first row`() {
        // Prepare
        goneInJanuary()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.RightBracket, ']')
        shell.clear()
        val expected = listOf(null, null, "Rent") to emptyList<MtShortcut>()

        // Do
        hit(Key.Five, '5')
        val afterDigit = edited()
        press(Key.Enter)
        val afterEnter = edited()
        press(Key.Enter)
        val actual = listOf(afterDigit, afterEnter, edited()) to shell.toList()

        // Check
        assertEquals<Pair<List<String?>, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN the row typed into is gone in the month that came EXPECT it told with its name and nothing written`() {
        // Prepare
        goneInJanuary()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = emptyMap<CategoryId, Long>() to true

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5000")
        tap(Key.Enter)
        frames()
        val actual = allocations(january) to ("Не записано: 5000 \u2014 Food" in texts())

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN what was typed for a gone row is erased EXPECT nothing told`() {
        // Prepare
        goneInJanuary()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = false

        // Do
        tap(Key.RightBracket, ']')
        tap(Key.Five, '5')
        tap(Key.Backspace)
        frames()
        val actual = texts().any { it.startsWith("Не записано") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row menu asked before the month came EXPECT the typing moved to that row`() {
        // Prepare
        seed()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val at = described("Rent")!!.boundsInWindow.center
        val expected = mapOf(food to 500L, rent to 700L)

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("5")
        scene!!.sendPointerEvent(PointerEventType.Move, at)
        scene!!.sendPointerEvent(
            PointerEventType.Press, at, buttons = PointerButtons(isSecondaryPressed = true), button = PointerButton.Secondary,
        )
        scene!!.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Secondary)
        tapDigits("7")
        tap(Key.Enter)
        frames()
        val actual = allocations(january)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed right after Enter EXPECT that amount undone and the next cell closed unwritten`() {
        // Prepare
        seed()
        allocate(december, food, 100)
        show()
        press(Key.Enter)
        type("500")
        shellUndoes = true
        val expected = mapOf(food to 100L) to null

        // Do
        tap(Key.Enter)
        tap(Key.Z, 'z', ctrl = true)
        frames()
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed twice after two amounts EXPECT both undone`() {
        // Prepare
        seed()
        allocate(december, food, 100)
        allocate(december, rent, 200)
        show()
        press(Key.Enter)
        type("5")
        press(Key.Enter)
        type("7")
        press(Key.Enter)
        val expected = mapOf(food to 100L, rent to 200L) to null

        shellUndoes = true

        // Do
        press(Key.Z, 'z', ctrl = true)
        press(Key.Z, 'z', ctrl = true)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the cursor is put after a gone row EXPECT the card of the row it went to`() {
        // Prepare
        goneInJanuary()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.RightBracket, ']')
        val expected = 1 to 0

        // Do
        val before = texts().count { it == "Rent" }
        press(Key.Enter)
        val actual = (texts().count { it == "Rent" } - before).coerceAtMost(1) to before

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the cursor is put after a gone row on a narrow window EXPECT no card opened`() {
        // Prepare
        goneInJanuary()
        show(window = 1024)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.RightBracket, ']')
        val expected = false

        // Do
        press(Key.Enter)
        val actual = "Rent" in texts()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount erased and entered for a gone row EXPECT the zero told as not written`() {
        // Prepare
        goneInJanuary()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val expected = emptyMap<CategoryId, Long>() to true

        // Do
        tap(Key.RightBracket, ']')
        tap(Key.Five, '5')
        tap(Key.Backspace)
        tap(Key.Enter)
        frames()
        val actual = allocations(january) to ("Не записано: 0 \u2014 Food" in texts())

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN two cells of a sheet put into a field EXPECT the field to stay and nothing written`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        val expected = emptyMap<CategoryId, Long>() to "Food"

        // Do
        type("11000\n12000")
        press(Key.Enter)
        val actual = allocations(december) to edited()

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, String?>>(expected, actual)
    }

    /** «Food» is gone in January, the cursor moved by Enter to the first row of the month. */
    private fun movedByEnter() {
        goneInJanuary()
        show()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.RightBracket, ']')
        press(Key.Enter)
    }

    /** «4325» and Enter, as from a keyboard: an open field takes characters as the keyboard of a system gives them. */
    private fun amount() {
        hit(Key.Four, '4')
        if (field() != null) {
            type("325")
        } else {
            hit(Key.Three, '3')
            hit(Key.Two, '2')
            hit(Key.Five, '5')
        }
        press(Key.Enter)
    }

    @Test
    fun `WHEN an amount typed after the Enter that only moved the cursor EXPECT nothing written`() {
        // Prepare
        movedByEnter()
        val expected = emptyMap<CategoryId, Long>()

        // Do
        amount()
        val actual = allocations(january)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN an arrow pressed after the Enter that only moved the cursor EXPECT the amount written`() {
        // Prepare
        movedByEnter()
        hit(Key.Four, '4')
        val expected = mapOf(utilities to 432_500L)

        // Do
        press(Key.DirectionDown)
        amount()
        val actual = allocations(january)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN a row clicked after the Enter that only moved the cursor EXPECT the amount written`() {
        // Prepare
        movedByEnter()
        val expected = mapOf(utilities to 432_500L)

        // Do
        click("Utilities")
        amount()
        val actual = allocations(january)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN the month turns after the Enter that only moved the cursor EXPECT the amount still dropped`() {
        // Prepare
        movedByEnter()
        val expected = emptyMap<CategoryId, Long>()

        // Do
        tap(Key.RightBracket, ']')
        tapDigits("4325")
        tap(Key.Enter)
        frames()
        val actual = allocations(YearMonth(2027, 2))

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    /** Two clicks of [pointer] in one spot of the allocated cell of «Food», [pause] ms apart. */
    private fun clickTwice(pause: Long, pointer: PointerType = PointerType.Mouse) {
        val at = cell("Food").center
        repeat(2) { click ->
            val millis = 1_000 + click * pause
            if (click > 0) clock += pause.milliseconds
            scene!!.sendPointerEvent(PointerEventType.Move, at, timeMillis = millis, type = pointer)
            scene!!.sendPointerEvent(PointerEventType.Press, at, timeMillis = millis, type = pointer)
            scene!!.sendPointerEvent(PointerEventType.Release, at, timeMillis = millis + 1, type = pointer)
            frames()
        }
    }

    private fun typedOverAfterTwoClicks(pause: Long, pointer: PointerType): Long? {
        seed()
        allocate(december, food, 11_500_000)
        show()
        clickTwice(pause, pointer)
        type("770")
        press(Key.Enter)
        return allocations(december)[food]
    }

    @Test
    fun `WHEN a cell clicked twice in one spot at once EXPECT the amount typed over the old one`() {
        // Prepare
        val expected = 77_000L

        // Do
        val actual = typedOverAfterTwoClicks(150, PointerType.Mouse)

        // Check
        assertEquals<Long?>(expected, actual)
    }

    @Test
    fun `WHEN a cell tapped twice in one spot at once EXPECT the amount typed over the old one`() {
        // Prepare
        val expected = 77_000L

        // Do
        val actual = typedOverAfterTwoClicks(150, PointerType.Touch)

        // Check
        assertEquals<Long?>(expected, actual)
    }

    @Test
    fun `WHEN the open cell clicked again later EXPECT the cursor placed in the amount`() {
        // Prepare
        seed()
        allocate(december, food, 10_000)
        show()
        val expected = false

        // Do
        clickTwice(600)
        type("7")
        val actual = field()!!.config[SemanticsProperties.EditableText].text == "7"

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the open cell tapped again later EXPECT the cursor placed in the amount`() {
        // Prepare
        seed()
        allocate(december, food, 10_000)
        show()
        val expected = false

        // Do
        clickTwice(600, PointerType.Touch)
        type("7")
        val actual = field()!!.config[SemanticsProperties.EditableText].text == "7"

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two cells of a sheet pasted into a field EXPECT nothing written, no message and the field kept`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        val expected = Triple(emptyMap<CategoryId, Long>(), false, "Food")

        // Do
        type("11000\t12000")
        press(Key.Enter)
        val actual = Triple(allocations(december), texts().any { it.startsWith("Не записано") }, edited())

        // Check
        assertEquals<Triple<Map<CategoryId, Long>, Boolean, String?>>(expected, actual)
    }

    /** «Food» in edit refused [pasted] and was left by a click on «Rent»: what got to the budget and what was told. */
    private fun leftAfterPaste(pasted: String, then: () -> Unit = {}): Pair<Map<CategoryId, Long>, List<String>> {
        seed()
        show()
        press(Key.Enter)
        type("78")
        type(pasted)
        then()
        click(cell("Rent"))
        return allocations(december) to texts().filter { it.startsWith("Не записано") }
    }

    @Test
    fun `WHEN a field with a refused paste left by a click on another cell EXPECT the paste told as not written`() {
        // Prepare
        val expected = emptyMap<CategoryId, Long>() to listOf("Не записано: 11000 12000 \u2014 Food")

        // Do
        val actual = leftAfterPaste("11000\r\n12000\n")

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN a long refused paste left EXPECT it cut in the message`() {
        // Prepare
        val expected = emptyMap<CategoryId, Long>() to
            listOf("Не записано: 11000 12000 13000 14000 15000 16000 1700\u2026 \u2014 Food")

        // Do
        val actual = leftAfterPaste("11000\t12000\t13000\t14000\t15000\t16000\t17000\t18000")

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN a refused paste cancelled with Esc EXPECT no message`() {
        // Prepare
        val expected = emptyMap<CategoryId, Long>() to emptyList<String>()

        // Do
        val actual = leftAfterPaste("11000\t12000") { press(Key.Escape) }

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN the text is corrected after a refused paste EXPECT the number written and no message`() {
        // Prepare
        val silent = emptyList<String>()

        // Do
        val (written, told) = leftAfterPaste("11000\t12000") {
            field()!!.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("9"))
            frames()
            press(Key.Enter)
        }

        // Check
        assertEquals(mapOf(food to 900L) to silent, written to told)
    }

    @Test
    fun `WHEN Ctrl+Z follows a refused paste EXPECT the write before it kept and no message`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("9")
        press(Key.Enter)
        val expected = Triple(mapOf(food to 900L), emptyList<String>(), "Rent")

        // Do
        type("11000\t12000")
        press(Key.Z, 'z', ctrl = true)
        val actual = Triple(allocations(december), texts().filter { it.startsWith("Не записано") }, edited())

        // Check
        assertEquals<Triple<Map<CategoryId, Long>, List<String>, String?>>(expected, actual)
    }

    /** What an on-screen keyboard or a browser types into the open cell, with no frame after it. */
    private fun typeAtOnce(text: String) {
        field()!!.config[SemanticsActions.InsertTextAtCursor].action!!.invoke(AnnotatedString(text))
    }

    @Test
    fun `WHEN the next month is clicked right after Enter and an amount typed on EXPECT each in its month`() {
        // Prepare
        seed()
        show()
        val next = described("Следующий месяц")!!.boundsInWindow.center
        press(Key.Enter)
        val expected = mapOf(food to 4_500_000L) to mapOf(rent to 300_000L)

        // Do
        typeAtOnce("45000")
        tap(Key.Enter)
        tapAt(next)
        tapDigits("3000")
        tap(Key.Enter)
        frames()
        val actual = allocations(december) to allocations(january)

        // Check
        assertEquals<Pair<Map<CategoryId, Long>, Map<CategoryId, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN Shift+Enter leads back before the write has come EXPECT an addition over the new amount`() {
        // Prepare
        seed()
        allocate(december, food, 100_000)
        show()
        press(Key.Enter)
        val expected = mapOf(food to 80_000L, rent to 30_000L)

        // Do
        typeAtOnce("500")
        tap(Key.Enter)
        typeAtOnce("300")
        tap(Key.Enter, shift = true)
        typeAtOnce("+300")
        tap(Key.Enter)
        frames()
        val actual = allocations(december)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN Shift+Enter leads back before the write has come and nothing is typed EXPECT the write kept`() {
        // Prepare
        seed()
        allocate(december, food, 100_000)
        show()
        press(Key.Enter)
        val expected = mapOf(food to 50_000L, rent to 30_000L)

        // Do
        typeAtOnce("500")
        tap(Key.Enter)
        typeAtOnce("300")
        tap(Key.Enter, shift = true)
        tap(Key.Enter)
        frames()
        val actual = allocations(december)

        // Check
        assertEquals<Map<CategoryId, Long>>(expected, actual)
    }

    @Test
    fun `WHEN the table goes away with a refused paste EXPECT it told once on the way back`() {
        // Prepare
        seed()
        show()
        press(Key.Enter)
        type("11000\n12000")
        val expected = listOf("Не записано: 11000 12000 \u2014 Food")

        // Do
        width = 400
        frames()
        width = 1440
        frames()
        val actual = texts().filter { it.startsWith("Не записано") }

        // Check
        assertEquals<List<String>>(expected, actual)
    }
}
