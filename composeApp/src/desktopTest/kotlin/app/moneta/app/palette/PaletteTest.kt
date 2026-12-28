package app.moneta.app.palette

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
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
import app.moneta.app.appModule
import app.moneta.app.di.featureModules
import app.moneta.app.navigation.AppShell
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.rates.di.ratesModule
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.di.syncModule
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val AWAIT_MILLIS = 20_000L
private const val SEARCH = "Перейти или сделать…"
private const val SHORTCUTS = "Сочетания клавиш"
private const val QUESTION = "Есть несохранённые правки"
private const val NO_MATCHES = "Ничего не нашлось"
private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/** The quick jump and the list of shortcuts over the shell, offscreen; the harness of `AppShellTest`. */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class PaletteTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private lateinit var application: KoinApplication
    private var scene: ImageComposeScene? = null
    private val stores = mutableListOf<ViewModelStore>()
    private var time = 0L

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = this@PaletteTest.dispatcher
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val replaced = module {
            single<SyncTokenStore> { InMemorySyncTokenStore() }
            single<PlatformSync> { PlatformSync { } }
            single { JoinLinkInbox() }
            single<TodaySource> { TodaySource { flowOf(day) } }
        }
        application = koinApplication { modules(listOf(appModule, databaseModule(platform), ratesModule, syncModule) + featureModules + replaced) }
        val job = CoroutineScope(dispatcher).async { fill() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        show()
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
        stores.forEach { it.clear() }
        application.close()
        Dispatchers.resetMain()
    }

    private suspend fun fill() {
        val accounts = application.koin.get<AccountRepository>()
        val card = accounts.create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 100_000_00, day, null))
        accounts.create(AccountInput("Наличные", AccountType.CASH, AMD, true, false, 5_000_00, day, null))
        application.koin.get<OperationRepository>()
            .create(OperationInput(day, OperationDetails.Expense(card, 1_500_00, null, null), "кофе", emptySet()))
    }

    private fun frames(count: Int = 20) = repeat(count) {
        time += 16_000_000L
        scene?.render(time)
        dispatcher.scheduler.advanceTimeBy(16)
        dispatcher.scheduler.runCurrent()
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + AWAIT_MILLIS
        frames()
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "No $what on screen: ${texts()}" }
            Thread.sleep(2)
            frames(1)
        }
    }

    private fun show() {
        val models = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore().also(stores::add)
        }
        val life = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        life.registry.currentState = Lifecycle.State.RESUMED
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        scene = ImageComposeScene(1440, 900, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides models,
                LocalLifecycleOwner provides life,
                LocalNavigationEventDispatcherOwner provides navigation,
            ) {
                KoinIsolatedContext(application) { MonetaTheme(darkTheme = false) { AppShell(null) } }
            }
        }
        await("feed") { has("кофе", part = true) }
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene?.semanticsOwners.orEmpty().flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun texts(): List<String> = nodes().flatMap { it.strings() }

    private fun has(text: String, part: Boolean = false): Boolean = texts().any { if (part) text in it else it == text }

    private fun click(text: String, part: Boolean = false, atStart: Boolean = false) {
        await("«$text»") { has(text, part) }
        val bounds = nodes().first { node -> node.strings().any { if (part) text in it else it == text } }.boundsInWindow
        clickAt(Offset(if (atStart) bounds.left + 1 else bounds.center.x, bounds.center.y))
    }

    private fun clickAt(at: Offset) {
        scene?.sendPointerEvent(PointerEventType.Move, at)
        scene?.sendPointerEvent(PointerEventType.Press, at)
        scene?.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    private fun press(key: Key, char: Char? = null, command: Boolean = false, shift: Boolean = false) {
        scene?.sendKeyEvent(
            KeyEvent(key, KeyEventType.KeyDown, codePoint = char?.code ?: 0, isCtrlPressed = command, isShiftPressed = shift),
        )
        frames()
        scene?.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = command, isShiftPressed = shift))
        frames()
    }

    private fun openQuickJump() {
        press(Key.K, command = true)
        await("the quick jump") { has(SEARCH) }
    }

    /** Typed characters do not reach a field of an offscreen scene. */
    private fun search(text: String) {
        val field = nodes().first { node -> SEARCH in node.strings() && node.config.getOrNull(SemanticsActions.SetText) != null }
        field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
        frames()
    }

    @Test
    fun `WHEN Ctrl K then Esc are pressed EXPECT the quick jump open and then gone`() {
        // Prepare
        val expected = listOf(true, false)

        // Do
        openQuickJump()
        val open = has(SEARCH)
        press(Key.Escape)
        val actual = listOf(open, has(SEARCH))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the dimmed window is clicked EXPECT the quick jump closed`() {
        // Prepare
        openQuickJump()
        val expected = false

        // Do
        clickAt(Offset(5f, 890f))
        val actual = has(SEARCH)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen in the quick jump EXPECT its operations`() {
        // Prepare
        openQuickJump()
        search("Налич")
        val expected = true

        // Do
        press(Key.Enter)
        await("the filter") { has(NO_MATCHES) && !has(SEARCH) }
        val actual = has(NO_MATCHES)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a section is chosen over typed text EXPECT the question first`() {
        // Prepare
        press(Key.N, 'n')
        click("Тип операции: Расход")
        click("В форме…")
        await("the card") { has("Сумма расхода") }
        press(Key.Five, '5')
        openQuickJump()
        search("Курсы валют")
        val expected = true to false

        // Do
        press(Key.Enter)
        await("the question") { has(QUESTION) }
        val actual = has(QUESTION) to has("Регулярные")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen over typed text EXPECT the question first`() {
        // Prepare
        press(Key.N, 'n')
        click("Тип операции: Расход")
        click("В форме…")
        await("the card") { has("Сумма расхода") }
        press(Key.Five, '5')
        openQuickJump()
        search("Налич")
        val expected = true to false

        // Do
        press(Key.Enter)
        frames(60)
        val actual = has(QUESTION) to has(NO_MATCHES)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN question mark is pressed EXPECT the list of shortcuts`() {
        // Prepare
        val expected = true

        // Do
        press(Key.Slash, '?', shift = true)
        await("the list") { has(SHORTCUTS) }
        val actual = has("этот список")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN question mark is pressed in a text field EXPECT no list of shortcuts`() {
        // Prepare
        click("кофе", part = true, atStart = true)
        click("Комментарий операции")
        val expected = false

        // Do
        press(Key.Slash, '?', shift = true)
        val actual = has(SHORTCUTS)

        // Check
        assertEquals(expected, actual)
    }
}
