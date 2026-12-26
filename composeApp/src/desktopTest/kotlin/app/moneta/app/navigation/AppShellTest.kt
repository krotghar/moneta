package app.moneta.app.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.JoinLink
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.di.syncModule
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val WIDE = 1440
private const val COMPACT = 1000
private const val PHONE = 390
private const val AWAIT_MILLIS = 20_000L
private const val QUESTION = "Есть несохранённые правки"
private const val NO_MATCHES = "Ничего не нашлось"
private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/**
 * The shell as a whole, offscreen. Main and the database run on virtual time; what still runs on threads of its own
 * (the budget, the deletion) is awaited by condition.
 */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class AppShellTest {
    private val dispatcher = StandardTestDispatcher()
    private val quickEntries = QuickEntryInbox()
    private val joinLinks = JoinLinkInbox()
    private lateinit var application: KoinApplication
    private val koin: Koin get() = application.koin
    private var cash: AccountId? = null
    private var scene: ImageComposeScene? = null
    private val stores = mutableListOf<ViewModelStore>()
    private var time = 0L

    @BeforeTest
    fun setUp() {
        // Unconfined: the lifecycle asks `Main` for its thread and waits for the answer.
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = this@AppShellTest.dispatcher
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val replaced = module {
            single<SyncTokenStore> { InMemorySyncTokenStore() }
            single<PlatformSync> { PlatformSync { } }
            single { joinLinks }
            single<TodaySource> { TodaySource { flowOf(day) } }
        }
        application = koinApplication { modules(listOf(appModule, databaseModule(platform), ratesModule, syncModule) + featureModules + replaced) }
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
        stores.forEach { it.clear() }
        application.close()
        Dispatchers.resetMain()
    }

    /** Not `runTest`: the tickers of the shell never let it become idle. */
    private fun seed() {
        val job = CoroutineScope(dispatcher).async { fill() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
    }

    private fun addBankAccount() {
        val accounts = koin.get<AccountRepository>()
        val job = CoroutineScope(dispatcher).async {
            accounts.create(AccountInput("Зарплатная", AccountType.BANK_ACCOUNT, AMD, true, false, 0, day, null))
        }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
    }

    private suspend fun fill() {
        val accounts = koin.get<AccountRepository>()
        val card = accounts.create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 100_000_00, day, null))
        cash = accounts.create(AccountInput("Наличные", AccountType.CASH, AMD, true, false, 5_000_00, day, null))
        koin.get<OperationRepository>().create(OperationInput(day, OperationDetails.Expense(card, 1_500_00, null, null), "кофе", emptySet()))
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

    private fun show(width: Int) {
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
        scene = ImageComposeScene(width, 900, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides models,
                LocalLifecycleOwner provides life,
                LocalNavigationEventDispatcherOwner provides navigation,
            ) {
                KoinIsolatedContext(application) { MonetaTheme(darkTheme = false) { AppShell(quickEntries) } }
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

    /** [last] — the one drawn last: in the content, not in the side panel. */
    private fun click(text: String, part: Boolean = false, atStart: Boolean = false, last: Boolean = false) {
        await("«$text»") { has(text, part) }
        val matching = nodes().filter { node -> node.strings().any { if (part) text in it else it == text } }
        val bounds = (if (last) matching.last() else matching.first()).boundsInWindow
        val at = Offset(if (atStart) bounds.left + 1 else bounds.center.x, bounds.center.y)
        scene?.sendPointerEvent(PointerEventType.Move, at)
        scene?.sendPointerEvent(PointerEventType.Press, at)
        scene?.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    private fun press(key: Key, char: Char? = null, command: Boolean = false) {
        scene?.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, codePoint = char?.code ?: 0, isCtrlPressed = command))
        frames()
        scene?.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = command))
        frames()
    }

    /** The section of the panel or of the bottom bar that is selected. */
    private fun selected(): String? {
        fun labels(node: SemanticsNode): List<String> = node.strings() + node.children.flatMap(::labels)
        val sections = listOf("Операции", "Счета", "Бюджет", "Аналитика", "Ещё")
        return nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
            .flatMap(::labels).firstOrNull { it in sections }
    }

    private fun openForm() {
        click("кофе", part = true, atStart = true)
        click("Ещё действия")
        click("Открыть форму")
        await("the form") { has("Изменить операцию") }
    }

    private fun typedNewOperation() {
        press(Key.N, 'n')
        await("the card") { has("Сумма расхода") }
        press(Key.Five, '5')
    }

    @Test
    fun `WHEN a section is clicked over typed text EXPECT the question and the move after the answer`() {
        // Prepare
        seed()
        val expected = listOf("Операции" to true, "Счета" to false, "Операции" to true, "Счета" to false)

        // Do
        val actual = listOf(WIDE, COMPACT).flatMap { width ->
            scene?.close()
            show(width)
            click("Операции")
            typedNewOperation()
            click("Счета")
            val asked = selected() to has(QUESTION)
            click("Не сохранять")
            listOf(asked, selected() to has(QUESTION))
        }

        // Check
        assertEquals(expected, actual)
    }

    /** The card «Карта», a bank account beside it and the reconciliation of the card, opened from «Счета». */
    private fun openReconciliation() {
        click("Счета")
        click("Карта", last = true)
        click("Ещё действия", last = true)
        click("Сверить с выпиской")
        await("the reconciliation") { has("Сверка с выпиской") }
    }

    /** The chips of the accounts tell nothing to semantics: the chosen one is the filled one. */
    private fun chosen(account: String): Boolean {
        scene?.sendPointerEvent(PointerEventType.Move, Offset.Zero)
        frames()
        val name = nodes().last { account in it.strings() }.boundsInWindow
        val pixels = checkNotNull(scene).render(time).toComposeImageBitmap().toPixelMap()
        val inside = pixels[name.right.toInt() + 4, name.center.y.toInt()]
        val beside = pixels[name.right.toInt() + 4, name.top.toInt() - 14]
        return inside != beside
    }

    @Test
    fun `WHEN a reconciliation switched to another account is asked for again EXPECT the card's own and the panel shown`() {
        // Prepare
        seed()
        addBankAccount()
        show(WIDE)
        openReconciliation()
        click("Зарплатная", last = true)
        val expected = listOf(true, true)

        // Do
        click("Счета")
        click("Счета")
        openReconciliation()

        // Check
        val actual = listOf(chosen("Карта"), has("Аналитика"))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family is left over the reconciliation EXPECT it back at its start`() {
        // Prepare
        seed()
        addBankAccount()
        show(WIDE)
        openReconciliation()
        val family = koin.get<FamilyScope>()
        family.onSync(SyncStatus.Connected("Family", null, "one", null, 0, false, null, 0))
        click("Зарплатная", last = true)
        // The card of the route is asked about: the clicked chip keeps the focus, which paints it too.
        val expected = false to true

        // Do
        val before = chosen("Карта")
        family.onSync(SyncStatus.NotConnected)
        frames()

        // Check
        val actual = before to chosen("Карта")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is a phone EXPECT the bottom bar and no shortcuts`() {
        // Prepare
        seed()
        show(PHONE)
        val expected = "Операции" to false

        // Do
        press(Key.N, 'n')
        press(Key.Two, '2')
        val actual = selected() to has("Сумма расхода")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN section keys are pressed EXPECT their sections`() {
        // Prepare
        seed()
        show(WIDE)
        val expected = listOf("Счета", "Бюджет", "Операции")

        // Do
        val actual = listOf(Key.Two to '2', Key.Three to '3', Key.One to '1').map { (key, char) ->
            press(key, char)
            selected()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 1 and N are pressed in the entry EXPECT the section kept and the digit in the amount`() {
        // Prepare
        seed()
        show(WIDE)
        press(Key.N, 'n')
        await("the card") { has("Сумма расхода") }
        press(Key.Two, '2')
        press(Key.Three, '3')
        // The cursor before the first digit.
        click("23", atStart = true)
        val expected = "Операции" to true

        // Do
        press(Key.One, '1')
        press(Key.N, 'n')
        val actual = selected() to has("123")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a shortcut arrives over typed text EXPECT the question and the new entry after the answer`() {
        // Prepare
        seed()
        show(WIDE)
        typedNewOperation()
        val expected = listOf(true, true)

        // Do
        quickEntries.offer(QuickEntry(QuickEntryKind.INCOME))
        frames()
        val asked = has(QUESTION)
        click("Не сохранять")
        await("the income") { has("Сумма дохода") }
        val actual = listOf(asked, quickEntries.pending.value == null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an invitation link arrives over typed text and the user stays EXPECT the entry kept and the link dropped`() {
        // Prepare
        seed()
        show(WIDE)
        typedNewOperation()
        val expected = listOf(true, true, true)

        // Do
        joinLinks.offer(JoinLink(null, "ABCD2345"))
        await("the question") { has(QUESTION) }
        click("Остаться")
        val actual = listOf(selected() == "Операции", has("Сумма расхода"), joinLinks.pending.value == null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an invitation link arrives over typed text and it is dropped EXPECT the sync screen`() {
        // Prepare
        seed()
        show(COMPACT)
        typedNewOperation()
        joinLinks.offer(JoinLink(null, "ABCD2345"))
        await("the question") { has(QUESTION) }
        val expected = "Ещё"

        // Do
        click("Не сохранять")
        await("the sync section") { selected() == "Ещё" }
        val actual = selected()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account of the panel is clicked twice EXPECT the feed filtered and then whole`() {
        // Prepare
        seed()
        show(WIDE)
        val expected = listOf(true, false)

        // Do
        click("Наличные")
        await("the filter") { has(NO_MATCHES) }
        val filtered = has(NO_MATCHES)
        click("Наличные")
        await("the operation") { has("кофе", part = true) }
        val actual = listOf(filtered, has(NO_MATCHES))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the filtered account is clicked over another screen EXPECT its operations and the filter kept`() {
        // Prepare
        seed()
        show(WIDE)
        click("Наличные")
        await("the filter") { has(NO_MATCHES) }
        click("Регулярные операции")
        await("the rules") { !has(NO_MATCHES) }
        val expected = cash to true

        // Do
        click("Наличные")
        await("the feed") { has(NO_MATCHES) }
        val actual = koin.get<FeedRequests>().account.value to has(NO_MATCHES)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation is asked over an edited card EXPECT one question`() {
        // Prepare
        seed()
        show(WIDE)
        openForm()
        press(Key.Seven, '7')
        val expected = listOf(true, false, true)

        // Do
        click("Новая операция")
        val asked = has(QUESTION)
        click("Не сохранять")
        await("the new entry") { has("Удалить операцию").not() && has("Сумма расхода") }
        val actual = listOf(asked, has(QUESTION), has("Сумма расхода"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited card is under another screen EXPECT a new operation asks before dropping it`() {
        // Prepare
        seed()
        show(WIDE)
        openForm()
        press(Key.Seven, '7')
        click("Регулярные операции")
        await("the rules") { !has("Изменить операцию") }
        val expected = listOf(true, false, true)

        // Do
        click("Новая операция")
        await("the question") { has(QUESTION) }
        val asked = has(QUESTION)
        click("Не сохранять")
        await("the new entry") { has("Сумма расхода") && !has("Изменить операцию") }
        val actual = listOf(asked, has(QUESTION), has("Сумма расхода"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is deleted and brought back by the keyboard EXPECT one step for it`() {
        // Prepare
        seed()
        show(WIDE)
        click("кофе", part = true, atStart = true)
        press(Key.Delete)
        await("the message") { has("Операция удалена") && !has("кофе", part = true) }
        val expected = listOf(true, true)

        // Do
        val actual = List(2) {
            press(Key.Z, command = true)
            await("the operation") { has("кофе", part = true) }
            has("кофе", part = true) && !has("Не удалось вернуть")
        }

        // Check
        assertEquals(expected, actual)
    }
}
