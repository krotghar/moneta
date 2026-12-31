package app.moneta.app.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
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
import app.moneta.app.TestMain
import app.moneta.app.appModule
import app.moneta.app.di.featureModules
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.core.rates.di.ratesModule
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.di.syncModule
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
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

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

private object NoNavigator : Navigator {
    override fun navigateTo(route: Route) = Unit
    override fun navigateBack() = Unit
}

/** What the app gives «Счета» of the debts, slot to slot, with the graph of the whole app. */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class AccountsSlotsTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private lateinit var main: TestMain
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountsSlotsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application by lazy {
        val replaced = module {
            single<SyncTokenStore> { InMemorySyncTokenStore() }
            single<PlatformSync> { PlatformSync { } }
            single<TodaySource> { TodaySource { flowOf(day) } }
        }
        koinApplication { modules(listOf(appModule, databaseModule(platform), ratesModule, syncModule) + featureModules + replaced) }
    }
    private val guard = MtLeaveGuard()
    private var debtKind by mutableStateOf<String?>(null)
    private var scene: ImageComposeScene? = null
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private var time = 0L

    @BeforeTest
    fun setUp() {
        main = TestMain(dispatcher.scheduler)
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
        models.viewModelStore.clear()
        main.reset { application.close() }
    }

    /** A person who owes 500, on the card of «Счета». */
    private fun showPerson() {
        val job = CoroutineScope(dispatcher).async {
            val account = application.koin.get<AccountRepository>()
                .create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 0, day, null))
            val person = application.koin.get<PayeeRepository>().create("Арам")
            application.koin.get<OperationRepository>()
                .create(OperationInput(day, OperationDetails.Debt(account, 500_00, DebtDirection.GIVEN, person), null, emptySet()))
            person
        }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        val person: PayeeId = job.getCompleted()
        val slots = accountsSlots(NoNavigator) {}
        val life = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }.also { it.registry.currentState = Lifecycle.State.RESUMED }
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        scene = ImageComposeScene(360, 900, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides models,
                LocalLifecycleOwner provides life,
                LocalNavigationEventDispatcherOwner provides navigation,
                LocalLeaveGuard provides guard,
            ) {
                KoinIsolatedContext(application) {
                    MonetaTheme(darkTheme = false) {
                        val id = person.value.toString()
                        val kind = debtKind
                        if (kind == null) {
                            slots.person(id, {}, {}, { debtKind = it })
                        } else {
                            slots.debt(id, kind, { debtKind = null }, { debtKind = null })
                        }
                    }
                }
            }
        }
        frames(60)
    }

    private fun frames(count: Int = 24) = repeat(count) {
        time += 16_000_000L
        dispatcher.scheduler.advanceTimeBy(16)
        dispatcher.scheduler.runCurrent()
        scene?.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene?.semanticsOwners.orEmpty().flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun has(text: String): Boolean = nodes().any { text in it.strings() }

    private fun click(text: String) {
        var node: SemanticsNode? = nodes().last { text in it.strings() }
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        checkNotNull(node) { "«$text» is no button" }.config[SemanticsActions.OnClick].action?.invoke()
        frames(60)
    }

    /** The amount of a debt is a card the keys type into. */
    private fun typeAmount(text: String) {
        val card = nodes().first {
            it.config.getOrNull(SemanticsProperties.Focused) != null && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Вам возвращают") == true
        }
        card.config[SemanticsActions.RequestFocus].action?.invoke()
        frames()
        text.forEach { char ->
            listOf(KeyEventType.KeyDown, KeyEventType.KeyUp).forEach { scene?.sendKeyEvent(KeyEvent(Key.Unknown, it, codePoint = char.code)) }
            frames()
        }
    }

    private fun money(minor: Long): String = formatAmount(Money(minor, AMD), AmountSign.None)

    @Test
    fun `WHEN a return of the person is saved EXPECT the person again with the new saldo`() {
        // Prepare
        showPerson()
        click("Вернули")
        typeAmount("200")
        val expected = null to true

        // Do
        click("Сохранить")
        val actual = debtKind to has(money(300_00))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card is left with a typed debt EXPECT the question and no move`() {
        // Prepare
        showPerson()
        click("Вернули")
        typeAmount("200")
        var moved = false
        val expected = true to false

        // Do
        guard.leave { moved = true }
        frames()
        val actual = has("Есть несохранённые правки") to moved

        // Check
        assertEquals(expected, actual)
    }
}
