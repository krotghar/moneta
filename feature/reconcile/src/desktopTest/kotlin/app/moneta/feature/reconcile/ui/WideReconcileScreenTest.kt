package app.moneta.feature.reconcile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.reconcile.logic.ReconcileEdits
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.feature.reconcile.logic.ReconcileViewModel
import app.moneta.feature.reconcile.logic.SYNTHETIC_STATEMENT_FILE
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
import org.koin.dsl.koinApplication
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
    private var time = 0L

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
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

    private fun show(card: AccountId) {
        val memory = ReconcileMemory()
        val viewModel = ReconcileViewModel(
            card,
            operations,
            accounts,
            application.koin.get<CategoryRepository>(),
            application.koin.get<PayeeRepository>(),
            { flowOf(day) },
            dispatcher,
        )
        val edits = ReconcileEdits(
            operations, accounts, application.koin.get<SavingsGoalRepository>(), UndoHistory(), CoroutineScope(dispatcher),
        )
        val life = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        life.registry.currentState = Lifecycle.State.RESUMED
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val navigator = object : Navigator {
            override fun navigateTo(route: Route) = Unit
            override fun navigateBack() = Unit
        }
        viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        frames()
        viewModel.compare()
        scene = ImageComposeScene(1440, 900, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides life,
                LocalNavigationEventDispatcherOwner provides navigation,
                LocalWindowLayout provides WindowLayout(1440.dp, 900.dp),
            ) {
                MonetaTheme(darkTheme = false) { ReconcileScreen(viewModel, navigator, memory, edits, clock) }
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

    private fun click(at: Offset) {
        scene?.sendPointerEvent(PointerEventType.Move, at)
        scene?.sendPointerEvent(PointerEventType.Press, at)
        scene?.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    private fun amounts(): List<Long> = run {
        operations.observeOperations().first().map { (it.details as OperationDetails.Expense).amountMinor }.sorted()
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
}
