package app.moneta.feature.reconcile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.reconcile.di.reconcileModule
import app.moneta.feature.reconcile.logic.FileState
import app.moneta.feature.reconcile.logic.KeptSession
import app.moneta.feature.reconcile.logic.ReconcileEdits
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.feature.reconcile.logic.ReconcilePage
import app.moneta.feature.reconcile.logic.ReconcileViewModel
import app.moneta.feature.reconcile.logic.SYNTHETIC_STATEMENT_FILE
import app.moneta.imports.statement.StatementParser
import app.moneta.imports.statement.model.StatementParseResult
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

private val day = LocalDate(2026, 12, 1)

/** The column of the first action stands after the amount of the app, the second one after the first (1440 wide). */
private const val GAP = 12f
private const val MAIN_WIDTH = 180f
private const val INSIDE = 20f

@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class, kotlin.time.ExperimentalTime::class)
class WideReconcileScreenTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@WideReconcileScreenTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val clock = TestTimeSource()
    private var scene: ImageComposeScene? = null
    private val stores = mutableListOf<ViewModelStore>()
    private var time = 0L

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
        stores.forEach { it.clear() }
        application.close()
        Dispatchers.resetMain()
    }

    private fun <T> run(block: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { block() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    private fun frames(count: Int = 20) = repeat(count) {
        time += 16_000_000L
        scene?.render(time)
        dispatcher.scheduler.advanceTimeBy(16)
        dispatcher.scheduler.runCurrent()
    }

    private fun card(): AccountId = run {
        accounts.create(AccountInput("Карта", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
    }

    private fun expense(card: AccountId, amountMinor: Long, dayOfMonth: Int) = run {
        val details = OperationDetails.Expense(card, amountMinor, null, null)
        operations.create(OperationInput(LocalDate(2026, 11, dayOfMonth), details, null, emptySet()))
    }

    private val memory = ReconcileMemory()

    private fun show(card: AccountId, picked: Boolean = true): ReconcileViewModel {
        val viewModel = ReconcileViewModel(
            card,
            operations,
            accounts,
            application.koin.get<CategoryRepository>(),
            application.koin.get<PayeeRepository>(),
            { flowOf(day) },
            application.koin.get<RecurringOperationRepository>(),
            dispatcher,
            memory.sessionOf(card, wide = true),
        )
        val edits = ReconcileEdits(
            operations, accounts, application.koin.get<SavingsGoalRepository>(), application.koin.get<RecurringOperationRepository>(),
            UndoHistory(), CoroutineScope(dispatcher),
        )
        val navigator = object : Navigator {
            override fun navigateTo(route: Route) = Unit
            override fun navigateBack() = Unit
        }
        if (picked) {
            viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
            frames()
            viewModel.compare()
        }
        compose(null) { ReconcileScreen(viewModel, navigator, memory, edits, clock) }
        return viewModel
    }

    private fun compose(models: ViewModelStoreOwner?, content: @Composable () -> Unit) {
        val life = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        life.registry.currentState = Lifecycle.State.RESUMED
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        scene = ImageComposeScene(1440, 900, Density(1f), coroutineContext = dispatcher) {
            val owner = models ?: remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalLifecycleOwner provides life,
                LocalNavigationEventDispatcherOwner provides navigation,
                LocalWindowLayout provides WindowLayout(1440.dp, 900.dp),
            ) {
                MonetaTheme(darkTheme = false, content = content)
            }
        }
        frames(40)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene?.semanticsOwners.orEmpty().flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    /** The first action of the row whose description has [row] in it, or the second one. */
    private fun actionAt(row: String, second: Boolean = false): Offset {
        val bounds = nodes().first { node -> node.strings().any { row in it } }.boundsInWindow
        val amount = nodes().filter { "Сумма" in it.strings() }.maxOf { it.boundsInWindow.right }
        val main = amount + GAP
        return Offset(if (second) main + MAIN_WIDTH + GAP + INSIDE else main + INSIDE, bounds.center.y)
    }

    private fun click(at: Offset, modifiers: PointerKeyboardModifiers = PointerKeyboardModifiers()) {
        scene?.sendPointerEvent(PointerEventType.Move, at)
        // The modifiers reach the table only with the buttons told as well.
        listOf(PointerEventType.Press, PointerEventType.Release).forEach { type ->
            scene?.sendPointerEvent(
                type,
                at,
                buttons = PointerButtons(isPrimaryPressed = type == PointerEventType.Press),
                keyboardModifiers = modifiers,
                button = PointerButton.Primary,
            )
        }
        frames()
    }

    private fun amounts(): List<Long> = run {
        operations.observeOperations().first().map { (it.details as OperationDetails.Expense).amountMinor }.sorted()
    }

    /** The screen of the route, with the models and the memory of the app's own module. */
    private fun showRoute(card: AccountId) {
        application.koin.loadModules(
            listOf(
                reconcileModule,
                module {
                    single { UndoHistory() }
                    single<TodaySource> { TodaySource { flowOf(day) } }
                },
            ),
        )
        val models = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore().also(stores::add)
        }
        val navigator = object : Navigator {
            override fun navigateTo(route: Route) = Unit
            override fun navigateBack() = Unit
        }
        compose(models) { KoinIsolatedContext(application) { ReconcileRouteScreen(navigator, card.value.toString()) } }
    }

    private fun texts(): List<String> = nodes().flatMap { it.strings() }

    @Test
    fun `WHEN the route opens on a wide window EXPECT the remembered rows`() {
        // Prepare
        val card = card()
        showRoute(card)
        val parsed = StatementParser.parse("statement.xls", SYNTHETIC_STATEMENT_FILE) as StatementParseResult.Parsed
        val kept = KeptSession(card)
        kept.state.value = kept.state.value.copy(file = FileState.Loaded(parsed.statement), page = ReconcilePage.Result)
        application.koin.get<ReconcileMemory>().keep(kept)
        frames()
        scene?.close()
        stores.forEach { it.clear() }
        val expected = true

        // Do
        showRoute(card)

        // Check
        val actual = texts().any { "BIG MARKET" in it }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fix is clicked twice in a row EXPECT only the clicked operation changed`() {
        // Prepare
        val card = card()
        expense(card, 300_000, 10)
        expense(card, 980_000, 15)
        show(card)
        val at = actionAt("BIG MARKET")
        val expected = listOf(300_000L, 990_000L)

        // Do
        click(at)
        click(at)

        // Check
        val actual = amounts()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the second click comes after the pause EXPECT the row that moved up changed too`() {
        // Prepare
        val card = card()
        expense(card, 300_000, 10)
        expense(card, 980_000, 15)
        show(card)
        val at = actionAt("BIG MARKET")
        val expected = listOf(310_000L, 990_000L)

        // Do
        click(at)
        clock += 500.milliseconds
        click(at)

        // Check
        val actual = amounts()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete is clicked twice in a row EXPECT one operation deleted`() {
        // Prepare
        val card = card()
        expense(card, 77_700, 22)
        expense(card, 88_800, 21)
        show(card)
        val at = actionAt("−777", second = true)
        val expected = listOf(88_800L)

        // Do
        click(at)
        click(at)

        // Check
        val actual = amounts()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete is clicked with Shift or Ctrl EXPECT nothing deleted`() {
        // Prepare
        val card = card()
        expense(card, 77_700, 22)
        show(card)
        // Not by the amount: with one operation the balance above the table reads the same.
        val at = actionAt("22 ноя", second = true)
        // The plain click at the end shows that the place is the right one.
        val expected = listOf(listOf(77_700L), emptyList())

        // Do
        click(at, PointerKeyboardModifiers(isShiftPressed = true))
        clock += 500.milliseconds
        click(at, PointerKeyboardModifiers(isMetaPressed = true))
        val withModifiers = amounts()
        clock += 500.milliseconds
        click(at)

        // Check
        val actual = listOf(withModifiers, amounts())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rows moved by themselves EXPECT a click right after it dropped`() {
        // Prepare
        val card = card()
        val first = expense(card, 77_700, 22)
        expense(card, 88_800, 21)
        show(card)
        val at = actionAt("−777", second = true)
        val expected = listOf(88_800L)

        // Do
        run { operations.delete(first) }
        frames()
        click(at)

        // Check
        val actual = amounts()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are more accounts than fit in a row EXPECT all of them on screen in full`() {
        // Prepare
        val names = List(9) { "Карта семьи номер ${it + 1}" }
        val ids = run {
            names.map { accounts.create(AccountInput(it, AccountType.CARD, CurrencyCode("AMD"), true, false, 0, day, null)) }
        }

        // Do
        show(ids.last(), picked = false)
        val actual = nodes().flatMap { node -> node.strings().filter { it in names && node.boundsInWindow.width == node.size.width.toFloat() } }

        // Check
        assertEquals(names, actual.distinct().sorted())
    }

    @Test
    fun `WHEN a statement is picked on a new screen EXPECT it remembered for its account`() {
        // Prepare
        val card = card()
        val other = run {
            accounts.create(AccountInput("Вторая", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, day, null))
        }
        val parsed = StatementParser.parse("statement.xls", SYNTHETIC_STATEMENT_FILE) as StatementParseResult.Parsed
        val switched = memory.sessionOf(card, wide = true)
        switched.state.value = switched.state.value.copy(accountId = other, file = FileState.Loaded(parsed.statement))
        memory.keep(switched)
        val viewModel = show(card, picked = false)
        val expected = viewModel.kept

        // Do
        viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        frames()

        // Check
        val actual = memory.sessionOf(card, wide = true)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a sync gives a row a pair EXPECT a click right after it dropped`() {
        // Prepare
        val card = card()
        show(card)
        val at = actionAt("BIG MARKET")
        val expected = listOf(980_000L)

        // Do
        expense(card, 980_000, 15)
        frames()
        click(at)

        // Check
        val actual = amounts()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a sync gives a row another pair EXPECT a click right after it dropped`() {
        // Prepare
        val card = card()
        val first = expense(card, 980_000, 15)
        show(card)
        val at = actionAt("BIG MARKET")
        val expected = listOf(970_000L)

        // Do
        run { operations.delete(first) }
        expense(card, 970_000, 15)
        frames()
        click(at)

        // Check
        val actual = amounts()
        assertEquals(expected, actual)
    }
}
