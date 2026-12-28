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
import org.junit.Rule
import org.koin.core.module.dsl.viewModel
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.card.AccountCardScreen
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationDetails
import androidx.compose.runtime.Composable
import kotlin.uuid.Uuid
import app.moneta.feature.accounts.AMD
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.money.Money
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountId
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.component.formatShortDate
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
    @get:Rule
    val swing = SwingThreadRule()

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

    private fun open(detail: AccountsDetail) = open { AccountsScreen(NoNavigator, initialDetail = detail) }

    private fun open(content: @Composable () -> Unit) {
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
                        MtWindowLayout(Modifier.width(window.dp)) { content() }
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
        typeAtOnce(label, text)
        frames()
    }

    /** No frame after: the next key or character comes before the screen is composed again. */
    private fun typeAtOnce(label: String, text: String) {
        field(label).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
    }

    /** A key that lands before the next frame, the writes of the one before it done. */
    private fun pressAtOnce(key: Key) {
        scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        repeat(10) { dispatcher.scheduler.runCurrent() }
    }

    private fun <T> read(block: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { block() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    private fun has(text: String): Boolean {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene!!.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
            .any { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
    }

    private fun deposit(): String = read {
        application.koin.get<AccountRepository>()
            .create(AccountInput("Накопительный", AccountType.DEPOSIT, AMD, false, false, 100_000_000, today, null))
            .value.toString()
    }

    private fun goal(account: String, name: String): SavingsGoalId = read {
        application.koin.get<SavingsGoalRepository>()
            .create(AccountId(Uuid.parse(account)), SavingsGoalInput(name, 500_000_00, null))
    }

    private fun moves(): List<Long?> = read { application.koin.get<SavingsGoalRepository>().observeMoves().first().map { it.amountMinor } }

    private fun press(key: Key) {
        scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        frames()
    }

    private fun names(): List<String> = read { application.koin.get<AccountRepository>().observeAccounts().first().map { it.name } }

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

    /** «Сохранить» of the question asked on the way elsewhere. */
    private fun saveOnLeaving(): Boolean {
        var moved = false
        guard.leave { moved = true }
        frames()
        guard.save()
        frames(60)
        return moved
    }

    @Test
    fun `WHEN a new account is saved on leaving EXPECT it created once, the form closed and the move made`() {
        // Prepare
        open(AccountsDetail.New())
        type("Название", "Копилка")
        val expected = Triple(true, false, listOf("Копилка"))

        // Do
        val moved = saveOnLeaving()
        val actual = Triple(moved, guard.formOpen, names())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edited account is saved on leaving EXPECT the form closed and the move made`() {
        // Prepare
        val account = deposit()
        open(AccountsDetail.Edit(account))
        type("Название", "Вклад на ремонт")
        val expected = Triple(true, false, listOf("Вклад на ремонт"))

        // Do
        val moved = saveOnLeaving()
        val actual = Triple(moved, guard.formOpen, names())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new goal is saved on leaving EXPECT it created once, the form closed and the move made`() {
        // Prepare
        val account = deposit()
        open(AccountsDetail.GoalForm(account))
        type("Название", "Отпуск")
        type("Сколько нужно, ֏", "5000")
        val expected = Triple(true, false, 1)

        // Do
        val moved = saveOnLeaving()
        val goals = read { application.koin.get<SavingsGoalRepository>().observeGoals().first().size }
        val actual = Triple(moved, guard.formOpen, goals)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN «Разложить» is saved on leaving EXPECT one move, the form closed and the move made`() {
        // Prepare
        val account = deposit()
        goal(account, "Отпуск")
        open(AccountsDetail.Split(account))
        type("Отпуск", "15000")
        val expected = Triple(true, false, listOf<Long?>(15_000_00))

        // Do
        val moved = saveOnLeaving()
        val actual = Triple(moved, guard.formOpen, moves())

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

    @Test
    fun `WHEN Enter comes with the last character of «Разложить» EXPECT the whole amount moved`() {
        // Prepare
        val account = deposit()
        goal(account, "Отпуск")
        open(AccountsDetail.Split(account))
        type("Отпуск", "15000")
        val expected = listOf<Long?>(150_000_00)

        // Do
        typeAtOnce("Отпуск", "150000")
        press(Key.Enter)
        val actual = moves()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter comes with the last character of «Убрать из целей» EXPECT the whole amount taken`() {
        // Prepare
        val account = deposit()
        val trip = goal(account, "Отпуск")
        read { application.koin.get<SavingsGoalRepository>().move(today, mapOf(trip to 1_500_000_00L)) }
        open(AccountsDetail.TakeBack(account))
        type("Отпуск", "15000")
        val expected = setOf<Long?>(1_500_000_00, -500_000_00)

        // Do
        typeAtOnce("Отпуск", "500000")
        press(Key.Enter)
        val actual = moves().toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter comes with the last character of a goal form EXPECT the whole amount saved`() {
        // Prepare
        val account = deposit()
        open(AccountsDetail.GoalForm(account))
        type("Название", "Отпуск")
        type("Сколько нужно, ֏", "15000")
        val expected = listOf("Отпуск" to 150_000_00L)

        // Do
        typeAtOnce("Сколько нужно, ֏", "150000")
        press(Key.Enter)
        val actual = read { application.koin.get<SavingsGoalRepository>().observeGoals().first().map { it.name to it.targetMinor } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed again before the card has closed EXPECT one move written`() {
        // Prepare
        val account = deposit()
        goal(account, "Отпуск")
        open(AccountsDetail.Split(account))
        type("Отпуск", "1000")
        val expected = listOf<Long?>(1_000_00)

        // Do
        pressAtOnce(Key.Enter)
        pressAtOnce(Key.Enter)
        frames()
        val actual = moves()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two fields of an account change before the next frame EXPECT both saved`() {
        // Prepare
        open(AccountsDetail.New())
        val expected = listOf("Копилка" to 500_00L)

        // Do
        typeAtOnce("Название", "Копилка")
        typeAtOnce("Начальный остаток", "500")
        frames()
        press(Key.Enter)
        val actual = read {
            application.koin.get<AccountRepository>().observeAccounts().first().map { it.name to it.startBalance.amountMinor }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two fields of a goal change before the next frame EXPECT both saved`() {
        // Prepare
        val account = deposit()
        open(AccountsDetail.GoalForm(account))
        val expected = listOf("Отпуск" to 500_00L)

        // Do
        typeAtOnce("Название", "Отпуск")
        typeAtOnce("Сколько нужно, ֏", "500")
        frames()
        press(Key.Enter)
        val actual = read { application.koin.get<SavingsGoalRepository>().observeGoals().first().map { it.name to it.targetMinor } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new loan has no balance typed EXPECT what will be written said under the field`() {
        // Prepare
        open(AccountsDetail.New(AccountType.LOAN))
        type("Сумма кредита", "3000000")
        type("Ставка, % годовых", "14")
        val expected = true

        // Do
        type("Срок, мес.", "60")
        val note = "Запишется ${formatAmount(Money(-3_000_000_00, AMD), AmountSign.Auto)} на ${formatShortDate(LocalDate(2026, 11, 28))}"
        val actual = has(note)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card screen edits an account with operations on a wide window EXPECT the currency closed`() {
        // Prepare
        val account = deposit()
        read {
            application.koin.get<OperationRepository>()
                .create(OperationInput(today, OperationDetails.Income(AccountId(Uuid.parse(account)), 1_000, null, null), null, emptySet()))
        }
        application.koin.loadModules(
            listOf(
                module {
                    viewModel { (accountId: AccountId) ->
                        AccountCardViewModel(accountId, get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get())
                            .also { it.startEdit() }
                    }
                },
            ),
        )
        val expected = true

        // Do
        open { AccountCardScreen(NoNavigator, account) }
        val actual = has("Валюту нельзя менять: по счёту есть операции")

        // Check
        assertEquals(expected, actual)
    }
}
