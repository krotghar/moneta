package app.moneta.feature.accounts.editor

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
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
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.di.accountsModule
import app.moneta.feature.accounts.list.AccountsDetail
import app.moneta.feature.accounts.list.AccountsScreen
import app.moneta.feature.accounts.today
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
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private object NoNavigator : Navigator {
    override fun navigateTo(route: Route) = Unit
    override fun navigateBack() = Unit
}

private const val WIDE = 1440

/** «Счета» offscreen with the form of a new account in the card, on real repositories in memory. */
@OptIn(ExperimentalCoroutinesApi::class, InternalComposeUiApi::class)
class AccountFormCardTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountFormCardTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val fixed = module {
        single<TodaySource> { TodaySource { flowOf(today) } }
        single { UndoHistory() }
        single {
            BudgetService(
                settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                computeDispatcher = dispatcher,
            )
        }
    }
    private val application by lazy { koinApplication { modules(databaseModule(platform), ratesModule, accountsModule, fixed) } }
    private val guard = MtLeaveGuard()
    private var window by mutableStateOf(WIDE)
    private var time = 0L
    private var scene: ImageComposeScene? = null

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

    private fun open(detail: AccountsDetail) {
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val models = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val life = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }.also { it.registry.currentState = Lifecycle.State.RESUMED }
        scene = ImageComposeScene(WIDE, 900, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides navigation,
                LocalViewModelStoreOwner provides models,
                LocalLifecycleOwner provides life,
                LocalLeaveGuard provides guard,
            ) {
                KoinIsolatedContext(application) {
                    MonetaTheme(darkTheme = false) {
                        MtWindowLayout(Modifier.width(window.dp)) { AccountsScreen(NoNavigator, initialDetail = detail) }
                    }
                }
            }
        }
        frames(40)
    }

    private fun frames(count: Int = 24) = repeat(count) {
        time += 16_000_000L
        dispatcher.scheduler.advanceTimeBy(16)
        dispatcher.scheduler.runCurrent()
        scene!!.render(time)
    }

    private fun field(label: String): SemanticsNode {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene!!.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }.first {
            it.config.getOrNull(SemanticsProperties.EditableText) != null &&
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        }
    }

    private fun type(label: String, text: String) {
        field(label).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
        frames()
    }

    private fun press(key: Key) {
        scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        frames()
    }

    private fun names(): List<String> {
        val job = CoroutineScope(dispatcher).async { application.koin.get<AccountRepository>().observeAccounts().first() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted().map { it.name }
    }

    @Test
    fun `WHEN Enter pressed in a filled form EXPECT the account created`() {
        // Prepare
        open(AccountsDetail.New())
        type("Название", "Копилка")
        val expected = listOf("Копилка")

        // Do
        press(Key.Enter)
        val actual = names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saving with a bad rate EXPECT the cursor in the rate field and nothing created`() {
        // Prepare
        open(AccountsDetail.New(AccountType.DEPOSIT))
        type("Название", "Вклад")
        type("Ставка, % годовых", "девять")
        val expected = true to emptyList<String>()

        // Do
        press(Key.Enter)
        val actual = (field("Ставка, % годовых").config.getOrNull(SemanticsProperties.Focused) == true) to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving with something typed EXPECT the question and the move waiting`() {
        // Prepare
        open(AccountsDetail.New())
        type("Название", "Копилка")
        var moved = false
        val expected = true to false

        // Do
        guard.leave { moved = true }
        frames()
        val actual = guard.asking to moved

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window narrowed and widened again EXPECT the typed text kept`() {
        // Prepare
        open(AccountsDetail.New())
        type("Название", "Копилка")
        val expected = "Копилка"

        // Do
        window = 600
        frames()
        window = WIDE
        frames()
        val actual = field("Название").config[SemanticsProperties.EditableText].text

        // Check
        assertEquals(expected, actual)
    }
}
