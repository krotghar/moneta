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
import androidx.navigationevent.DirectNavigationEventInput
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
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.common.JoinLink
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebLoginLinkInbox
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.WebSignInCheck
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.di.syncModule
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.testing.SwingThreadRule
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.datetime.YearMonth
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.koin.compose.KoinIsolatedContext
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module

private const val WIDE = 1440
private const val COMPACT = 1000
private const val PHONE = 390
private const val AWAIT_MILLIS = 20_000L
private const val QUESTION = "Есть несохранённые правки"
private const val NO_MATCHES = "Ничего не нашлось"
private const val RULE = "аренда"
private const val TYPED = "проверка"
private const val RULE_TEXT = "5-го"
private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/**
 * The shell as a whole, offscreen. Main and the database run on virtual time; what still runs on threads of its own
 * (the budget, the deletion) is awaited by condition.
 */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class AppShellTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private lateinit var main: TestMain
    private val quickEntries = QuickEntryInbox()
    private val joinLinks = JoinLinkInbox()
    private val webLogins = WebLoginLinkInbox()
    private var webMember: String? = "Мама"
    private val approvedWebCodes = mutableListOf<String>()
    private val webSignIn = object : WebSignIn {
        override suspend fun memberName(): String? = webMember
        override suspend fun inspect(code: String): WebSignInCheck = WebSignInCheck.Found("Chrome · macOS")
        override suspend fun approve(code: String): SignInResult = SignInResult.Approved.also { approvedWebCodes += code }
    }
    private lateinit var application: KoinApplication
    private val koin: Koin get() = application.koin
    private var cash: AccountId? = null
    private var scene: ImageComposeScene? = null
    private val stores = mutableListOf<ViewModelStore>()
    private var time = 0L
    private var back = DirectNavigationEventInput()

    @BeforeTest
    fun setUp() {
        main = TestMain(dispatcher.scheduler)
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
            single { webLogins }
            single<WebSignIn> { webSignIn }
            single<TodaySource> { TodaySource { flowOf(day) } }
        }
        application = koinApplication { modules(listOf(appModule, databaseModule(platform), ratesModule, syncModule) + featureModules + replaced) }
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
        stores.forEach { it.clear() }
        main.reset { application.close() }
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

    private fun seedRule() {
        val job = CoroutineScope(dispatcher).async {
            koin.get<RecurringOperationRepository>().create(
                RecurringOperationInput(
                    OperationDetails.Expense(checkNotNull(cash), 700_00, null, null),
                    RULE,
                    RecurrenceRule(LocalDate(2026, 12, 5), null, PeriodUnit.MONTH, 1, monthDay = 5),
                ),
            )
        }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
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
        back = DirectNavigationEventInput()
        val models = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore().also(stores::add)
        }
        val life = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        life.registry.currentState = Lifecycle.State.RESUMED
        val navigation = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(back) }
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

    /**
     * [last] — the one drawn last: in the content, not in the side panel. [millis] — the time of the click: the table tells
     * a double click by it.
     */
    private fun click(
        text: String,
        part: Boolean = false,
        atStart: Boolean = false,
        last: Boolean = false,
        millis: Long = System.nanoTime() / 1_000_000,
    ) {
        await("«$text»") { has(text, part) }
        val matching = nodes().filter { node -> node.strings().any { if (part) text in it else it == text } }
        val bounds = (if (last) matching.last() else matching.first()).boundsInWindow
        // The start of a row of the table is its check box: past it, on the date, a click chooses the row and opens nothing.
        val start = if (bounds.width > 500) bounds.left + 60 else bounds.left + 1
        val at = Offset(if (atStart) start else bounds.center.x, bounds.center.y)
        scene?.sendPointerEvent(PointerEventType.Move, at, timeMillis = millis)
        scene?.sendPointerEvent(PointerEventType.Press, at, timeMillis = millis)
        scene?.sendPointerEvent(PointerEventType.Release, at, timeMillis = millis)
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

    private fun openNewForm() {
        click("Новая операция")
        await("the card") { has("Сумма расхода") }
    }

    /** The cursor is in the entry line. */
    private fun lineOpen(): Boolean = nodes().any { it.typed() == "" && "Кому или от кого" in it.strings() }

    private fun typedNewOperation() {
        openNewForm()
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
        // The row of the table: «Карта» alone is also the account of the side panel, there before the table is.
        click("Карта, ", part = true)
        click("Ещё действия", last = true)
        // The item of the menu, not the button of the section above the table.
        click("Сверить с выпиской", last = true)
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
    fun `WHEN a person deleted by another device has a debt EXPECT him and the debt on the accounts`() {
        // Prepare
        seed()
        val job = CoroutineScope(dispatcher).async {
            val person = koin.get<PayeeRepository>().create("Арам")
            koin.get<OperationRepository>().create(
                OperationInput(day, OperationDetails.Debt(checkNotNull(cash), 777_00, DebtDirection.GIVEN, person), null, emptySet()),
            )
            koin.get<MonetaDatabase>().payeeQueries.softDelete(1, 1, person.value.toString())
        }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        show(PHONE)
        val expected = listOf(true, true, true)

        // Do
        click("Счета", last = true)
        await("the accounts") { has("Наличные") }
        val actual = listOf("Мне должны", "Арам", "777").map { has(it, part = true) }

        // Check
        assertEquals(expected, actual)
    }

    private fun deleteOnPhone() {
        seed()
        show(PHONE)
        click("кофе", part = true)
        click("Удалить операцию")
        await("the message") { has("Операция удалена") && has("Новая операция") }
    }

    @Test
    fun `WHEN an operation is deleted in its form on a phone EXPECT it brought back from the feed`() {
        // Prepare
        deleteOnPhone()

        // Do
        click("Вернуть")
        await("the operation") { has("кофе", part = true) }
        val actual = has("Операция удалена")

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN a form is opened on a phone right after a deletion EXPECT no message over its buttons and the deletion kept`() {
        // Prepare
        deleteOnPhone()
        val expected = false to emptyList<String?>()

        // Do
        click("Новая операция")
        await("the form") { has("Сохранить") }
        frames(40)
        val left = onDatabase { koin.get<OperationRepository>().observeOperations().first().map { it.comment } }
        val actual = has("Вернуть") to left

        // Check
        assertEquals(expected, actual)
    }

    /**
     * Chooses «Продукты» for the only operation without a category and takes it back: what is stored after each of the two
     * and what has to be. [seeded] replaces the coffee of [seed].
     */
    private fun sortOnPhone(seeded: (suspend (AccountId) -> OperationDetails)? = null): Pair<List<Any?>, List<Any?>> {
        seed()
        val operations = koin.get<OperationRepository>()
        val food = onDatabase {
            koin.get<SettingsRepository>().setMainCurrency(AMD)
            koin.get<SettingsRepository>().setBudgetStartMonth(YearMonth(2026, 11))
            if (seeded != null) {
                operations.observeOperations().first().forEach { operations.delete(it.id) }
                val card = koin.get<AccountRepository>().observeAccounts(includeArchived = false).first().first { it.name == "Карта" }.id
                operations.create(OperationInput(day, seeded(card), "кофе", emptySet()))
            }
            koin.get<CategoryRepository>().create(CategoryInput(null, "Продукты", CategoryKind.EXPENSE, false, null, null))
        }
        fun stored(): OperationInput =
            onDatabase { operations.observeOperations().first().single().let { OperationInput(it.date, it.details, it.comment, it.tagIds) } }
        val before = stored()
        val sorted = before.copy(
            details = when (val details = before.details) {
                is OperationDetails.Expense -> details.copy(categoryId = food)
                is OperationDetails.Debt -> details.copy(categoryId = food)
                is OperationDetails.Transfer -> details.copy(categoryId = food)
                is OperationDetails.Income -> details.copy(categoryId = food)
            },
        )
        show(PHONE)
        click("без категории", part = true)
        click("разнести")
        click("Продукты")
        await("the message") { has("Вернуть") && has("Всё разобрано") }
        val written = stored()
        click("Вернуть")
        await("the row") { has("разнести") }
        return listOf(written, stored()) to listOf(sorted, before)
    }

    @Test
    fun `WHEN spending is given a category on a phone EXPECT only it written and taken back by the message`() {
        // Prepare and Do
        val (actual, expected) = sortOnPhone()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a given debt is given an envelope on a phone EXPECT the rest of it kept and the envelope taken back`() {
        // Prepare and Do
        val (actual, expected) = sortOnPhone { card ->
            OperationDetails.Debt(card, 500_00, DebtDirection.GIVEN, koin.get<PayeeRepository>().create("Арам"))
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer out of the budget is given an envelope on a phone EXPECT it written and taken back`() {
        // Prepare and Do
        val (actual, expected) = sortOnPhone { card ->
            val outside = koin.get<AccountRepository>().create(AccountInput("Кредит", AccountType.LOAN, AMD, false, false, 0, day, null))
            OperationDetails.Transfer(card, 500_00, outside, 500_00, null)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rule is deleted on a phone EXPECT it offered back and brought back`() {
        // Prepare
        seed()
        seedRule()
        show(PHONE)
        open(PhoneForm.Rule)
        fun stored() = onDatabase { koin.get<RecurringOperationRepository>().observeRecurringOperations().first().size }
        val expected = listOf(0, 1)

        // Do
        click("Ещё действия")
        click("Удалить правило")
        await("the message") { has("Правило удалено") && has("Вернуть") }
        val deleted = stored()
        click("Вернуть")
        await("the rule") { has(RULE, part = true) }
        val actual = listOf(deleted, stored())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit of another section is recorded on a phone EXPECT no message`() {
        // Prepare
        seed()
        show(PHONE)
        val expected = false

        // Do
        koin.get<UndoHistory>().record("Счёт изменён") {}
        frames()
        val actual = has("Счёт изменён")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two edits are made one after another on a phone EXPECT the last one offered back`() {
        // Prepare
        seed()
        show(PHONE)
        val undone = mutableListOf<String>()
        val history = koin.get<UndoHistory>()
        history.record("Первая", onPhone = true) { undone += "первая" }
        await("the first message") { has("Первая") }
        history.record("Вторая", onPhone = true) { undone += "вторая" }
        await("the second message") { has("Вторая") }
        val expected = listOf("вторая") to null

        // Do
        click("Вернуть")
        frames(60)
        // Taken back, its message is not kept to be said again.
        val actual = undone.toList() to history.notice.value

        // Check
        assertEquals<Pair<List<String>, Any?>>(expected, actual)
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
        openNewForm()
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
    fun `WHEN the QR of the web sign-in is read over typed text EXPECT the question with the browser and nothing approved or lost`() {
        // Prepare
        seed()
        show(COMPACT)
        typedNewOperation()

        // Do
        webLogins.offer("ABC234")
        await("the question") { has("Разрешить вход?") }
        val named = has("Chrome · macOS", part = true) && has("ABC\u00A0234", part = true)
        click("Отмена", last = true)
        await("the dialog gone") { !has("Разрешить вход?") }

        // Check
        val actual = listOf(named, approvedWebCodes, has("Сумма расхода"), webLogins.pending.value)
        assertEquals(listOf<Any?>(true, emptyList<String>(), true, null), actual)
    }

    @Test
    fun `WHEN the user allows the sign-in from the QR EXPECT its code approved`() {
        // Prepare
        seed()
        show(COMPACT)
        webLogins.offer("ABC234")
        await("the question") { has("Разрешить вход?") }

        // Do
        click("Разрешить вход")
        await("the answer") { has("Вход подтверждён") }

        // Check
        assertEquals(listOf("ABC234"), approvedWebCodes)
    }

    @Test
    fun `WHEN the QR is read on a phone outside a family EXPECT the reason`() {
        // Prepare
        webMember = null
        seed()
        show(COMPACT)

        // Do
        webLogins.offer("ABC234")
        await("the reason") { has("Войти можно только с устройства, которое в семье.") }

        // Check
        assertEquals(emptyList(), approvedWebCodes)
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
        click("Регулярные платежи")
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
    fun `WHEN a new operation is asked again over typed text EXPECT the same form and no question`() {
        // Prepare
        seed()
        show(WIDE)
        typedNewOperation()
        press(Key.Five, '5')
        val expected = listOf(false, true, true)

        // Do
        click("Новая операция", atStart = true)
        frames(60)
        val kept = has("55")
        press(Key.Six, '6')
        val actual = listOf(has(QUESTION), kept, has("556"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN N is pressed in another section EXPECT the entry line and no form`() {
        // Prepare
        seed()
        show(WIDE)
        press(Key.Three, '3')
        val expected = Triple("Операции", true, false)

        // Do
        press(Key.N, 'n')
        await("the line") { lineOpen() }
        val actual = Triple(selected(), lineOpen(), has("Сумма расхода"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation is asked in another section EXPECT its form over the operations`() {
        // Prepare
        seed()
        show(WIDE)
        press(Key.Three, '3')
        val expected = "Операции" to false

        // Do
        click("Новая операция")
        await("the form") { has("Сумма расхода") }
        val actual = selected() to lineOpen()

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
        await("the new entry") { !has("Удалить операцию") && has("Сумма расхода") }
        press(Key.Five, '5')
        press(Key.Five, '5')
        val actual = listOf(asked, has(QUESTION), has("55"))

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
        click("Регулярные платежи")
        await("the rules") { !has("Изменить операцию") }
        val expected = listOf(true, false, true)

        // Do
        click("Новая операция")
        await("the question") { has(QUESTION) }
        val asked = has(QUESTION)
        click("Не сохранять")
        await("the new entry") { !has("Изменить операцию") && has("Сумма расхода") }
        press(Key.Five, '5')
        press(Key.Five, '5')
        val actual = listOf(asked, has(QUESTION), has("55"))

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

    @Test
    fun `WHEN rows of the table are marked EXPECT the message of the undo above their bar`() {
        // Prepare
        seed()
        show(WIDE)
        koin.get<UndoHistory>().record("Шаг") {}
        await("the message") { has("Шаг") }
        fun bottom(): Float = nodes().first { "Шаг" in it.strings() }.boundsInWindow.bottom
        val before = bottom()
        click("кофе", part = true, atStart = true)
        val expected = 64f

        // Do
        press(Key.A, command = true)
        await("the bar") { has("Выбрано 1", part = true) }
        val actual = before - bottom()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form of the next operation is open EXPECT the message of the undo beside it`() {
        // Prepare
        seed()
        show(WIDE)
        koin.get<UndoHistory>().record("Шаг") {}
        await("the message") { has("Шаг") }
        fun box(text: String) = nodes().last { text in it.strings() }.boundsInWindow
        val expected = true

        // Do
        openNewForm()
        val actual = box("Вернуть").right < box("Сумма расхода").left

        // Check
        assertEquals(expected, actual)
    }

    private fun <T> onDatabase(block: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { block() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    /** «Арам» owes 500 ֏ taken from the card. */
    private fun seedDebt() {
        onDatabase {
            val card = koin.get<AccountRepository>().observeAccounts(includeArchived = false).first().first { it.name == "Карта" }.id
            val person = koin.get<PayeeRepository>().create("Арам")
            koin.get<OperationRepository>()
                .create(OperationInput(day, OperationDetails.Debt(card, 500_00, DebtDirection.GIVEN, person), null, emptySet()))
        }
    }

    private fun debts(): List<Long> = onDatabase {
        koin.get<OperationRepository>().observeOperations().first().mapNotNull { (it.details as? OperationDetails.Debt)?.amountMinor }
    }.sorted()

    private fun typeInto(label: String, text: String) {
        fun field() = nodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.EditableText) != null &&
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        }
        await("the field «$label»") { field() != null }
        field()?.config?.get(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text))
        frames()
    }

    /** The row of «Арам» on «Счета», «Вернули» of his card, and the amount. */
    private fun typedReturn() {
        click("Счета")
        click("Арам, ", part = true)
        click("Вернули")
        typeAmount("Вам возвращают", "200")
    }

    /** The amount of a debt is a card the keys type into. */
    private fun typeAmount(label: String, text: String) {
        fun card() = nodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.Focused) != null && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        }
        await("the amount «$label»") { card() != null }
        card()?.config?.get(SemanticsActions.RequestFocus)?.action?.invoke()
        frames()
        text.forEach { press(Key.Unknown, it) }
    }

    private fun money(minor: Long): String = formatAmount(Money(minor, AMD), AmountSign.None)

    @Test
    fun `WHEN a person of the accounts table returns a debt EXPECT their card with the new saldo`() {
        // Prepare
        seed()
        seedDebt()
        show(WIDE)
        typedReturn()
        val expected = listOf(200_00L, 500_00L) to true

        // Do
        press(Key.Enter)
        await("the person card") { has("История") && has(money(300_00)) }
        val actual = debts() to !has("Что происходит")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl Z follows the save of a debt at once EXPECT that debt taken back and the edit before kept`() {
        // Prepare
        seed()
        seedDebt()
        show(WIDE)
        var earlierUndone = false
        onDatabase { koin.get<UndoHistory>().record("Прежняя правка") { earlierUndone = true } }
        typedReturn()
        val expected = listOf(500_00L) to false

        // Do
        scene?.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown))
        scene?.sendKeyEvent(KeyEvent(Key.Z, KeyEventType.KeyDown, isCtrlPressed = true))
        await("the return taken back") { has("Что происходит").not() && debts() == listOf(500_00L) }
        frames(60)
        val actual = debts() to earlierUndone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is left over a typed debt EXPECT the question every time`() {
        // Prepare
        seed()
        seedDebt()
        show(WIDE)
        typedReturn()
        val expected = listOf(true, true, true)

        // Do
        val actual = listOf("Бюджет" to false, "Наличные, " to true, "Новая операция" to false).map { (target, part) ->
            click(target, part = part)
            has(QUESTION).also { click("Остаться") }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account of the table is clicked twice EXPECT its operations`() {
        // Prepare
        seed()
        show(WIDE)
        click("Счета")
        val expected = Triple("Операции", cash, true)

        // Do
        val first = System.nanoTime() / 1_000_000
        click("Наличные, ", part = true, millis = first)
        click("Наличные, ", part = true, millis = first + 100)
        await("the filtered feed") { has(NO_MATCHES) }
        val actual = Triple(selected(), koin.get<FeedRequests>().account.value, has(NO_MATCHES))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a typed debt is dropped on the way to another section EXPECT no form on the return to «Счета»`() {
        // Prepare
        seed()
        seedDebt()
        show(WIDE)
        typedReturn()
        click("Бюджет")
        click("Не сохранять")
        await("the other section") { selected() == "Бюджет" }
        val expected = Triple(false, true, listOf(500_00L))

        // Do
        click("Счета")
        await("the accounts") { has(money(500_00), part = true) }
        val actual = Triple(has("Что происходит"), has(money(500_00), part = true), debts())

        // Check
        assertEquals(expected, actual)
    }

    private fun SemanticsNode.typed(): String? = config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun fields(): List<String> = nodes().mapNotNull { it.typed() }

    private fun field(value: String): SemanticsNode? = nodes().firstOrNull { it.typed() == value }

    /** Replaces what the field holding [value] holds, as typing does: synthetic key events do not reach a text field. */
    private fun type(value: String, text: String) {
        await("the field «$value»") { field(value) != null }
        field(value)?.config?.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text))
        frames()
    }

    /** The form of a rule opened from the planned operation of the feed, with another amount typed into it. */
    private fun typedRuleForm() {
        click(RULE, part = true, atStart = true)
        await("the planned card") { has("Правило") }
        click(RULE_TEXT, part = true)
        await("the rule form") { has("Удалить правило") }
        type("700", "7700")
        check(field("7700") != null) { "Nothing typed: ${fields()}" }
    }

    @Test
    fun `WHEN the rule form is opened from the feed EXPECT the side panel`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        val expected = true

        // Do
        typedRuleForm()
        val actual = has("Новая операция")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the panel is used over a typed rule EXPECT the question each time`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        typedRuleForm()
        val expected = List(3) { true }

        // Do
        val actual = listOf("Счета", "Наличные", "Новая операция").map { target ->
            click(target)
            has(QUESTION).also { click("Остаться") }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a jump is chosen over a typed rule EXPECT the question first`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        typedRuleForm()
        val expected = true to "Операции"

        // Do
        press(Key.K, command = true)
        click("Распределить деньги")
        await("the question") { has(QUESTION) }
        val actual = has(QUESTION) to selected()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule form is closed EXPECT the feed it was opened from`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        typedRuleForm()
        val expected = "Операции" to false

        // Do
        click("Закрыть")
        click("Не сохранять")
        await("the feed") { has("кофе", part = true) }
        val actual = selected() to has("Удалить правило")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a typed rule is dropped for another section EXPECT the feed there on return`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        typedRuleForm()
        click("Счета")
        click("Не сохранять")
        await("the accounts") { selected() == "Счета" }
        val expected = false to false

        // Do
        click("Операции")
        await("the feed") { has("кофе", part = true) }
        val actual = (field("7700") != null) to has("Удалить правило")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a typed rule is dropped for a jump inside its section EXPECT the screen of the jump`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        typedRuleForm()
        val expected = true to false

        // Do
        press(Key.K, command = true)
        click("Разобрать операции без категории")
        click("Не сохранять")
        frames(60)
        // Only the screen of the jump says it: the feed has «Без категории» too. No budget here, so nothing to sort.
        val actual = has("Всё разобрано") to has("Удалить правило")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule form of an account card is closed EXPECT the side panel there and the card again`() {
        // Prepare
        seed()
        seedRule()
        show(WIDE)
        click("Счета")
        click("Наличные, ", part = true)
        await("the planned row") { has(RULE, part = true) }
        click(RULE, part = true)
        await("the rule form") { has("Удалить правило") }
        val expected = listOf(true, false, true)
        val panel = has("Новая операция")

        // Do
        click("Закрыть")
        await("the card") { !has("Удалить правило") }
        val actual = listOf(panel, has("Удалить правило"), selected() == "Счета")

        // Check
        assertEquals(expected, actual)
    }

    /** Dollars with a debt, a transfer and an expense, in a started budget. */
    private fun seedDollars(): String {
        val usd = CurrencyCode("USD")
        val opened = LocalDate(2026, 11, 5)
        val job = CoroutineScope(dispatcher).async {
            val settings = koin.get<SettingsRepository>()
            settings.setMainCurrency(AMD)
            settings.setBudgetStartMonth(YearMonth(2026, 11))
            koin.get<ExchangeRateRepository>()
                .upsert(ExchangeRateInput(LocalDate(2026, 11, 1), usd, AMD, FixedDecimal.parse("400"), RateSource.MANUAL))
            val accounts = koin.get<AccountRepository>()
            val card = accounts.create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 100_000_00, opened, null))
            val dollars = accounts.create(AccountInput("Доллары", AccountType.CASH, usd, true, false, 500_00, opened, null))
            val person = koin.get<PayeeRepository>().create("Арам")
            listOf(
                OperationDetails.Debt(dollars, 120_00, DebtDirection.GIVEN, person) to "ремонт",
                OperationDetails.Transfer(card, 41_000_00, dollars, 100_00, null) to "обмен",
                OperationDetails.Expense(dollars, 5_00, null, null) to "кофе",
            ).forEach { (details, comment) -> koin.get<OperationRepository>().create(OperationInput(day, details, comment, emptySet())) }
            dollars.value.toString()
        }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    /** All that the feed, the accounts and the budget say on a wide window, and the accounts on a phone. */
    private fun money(): List<List<String>> {
        fun section(title: String, last: Boolean, ready: String): List<String> {
            click(title, last = last)
            await(ready) { has(ready, part = true) }
            frames(60)
            return texts().sorted()
        }
        show(WIDE)
        frames(60)
        val feed = texts().sorted()
        val wide = listOf(section("Счета", last = false, "Расходится на"), section("Бюджет", last = false, "Свободно для распределения"))
        scene?.close()
        show(PHONE)
        return listOf(feed) + wide + listOf(section("Счета", last = true, "Расходится на"))
    }

    @Test
    fun `WHEN an account with operations was deleted by another device EXPECT every screen as if it was not`() {
        // Prepare
        val dollars = seedDollars()
        val queries = koin.get<MonetaDatabase>().accountQueries
        queries.softDelete(1, 1, dollars)
        val shown = money()
        scene?.close()

        // Do
        queries.restore(1, dollars)
        val expected = money()

        // Check
        assertEquals(expected, shown)
    }

    /** A form of the phone: how it is opened, its title and something to type into it. */
    private enum class PhoneForm(val title: String, val header: String) {
        Operation("Новая операция", "Закрыть"),
        Debt("Долг", "Закрыть"),
        Rule("Повтор", "Закрыть"),
        Account("Изменить счёт", "Назад"),
        NewAccount("Новый счёт", "Назад"),
        Category("Категория", "Назад"),
        NewCategory("Новая категория", ""),
        Goal("Новая цель", ""),
    }

    private fun seedForms() {
        seed()
        seedRule()
        onDatabase {
            koin.get<AccountRepository>().create(AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 900_000_00, day, null))
            koin.get<CategoryRepository>().create(CategoryInput(null, "Продукты", CategoryKind.EXPENSE, false, null, null))
        }
    }

    private fun open(form: PhoneForm) {
        when (form) {
            PhoneForm.Operation -> click("Новая операция")
            PhoneForm.Debt -> {
                click("Счета", last = true)
                click("Добавить")
                click("Долг", last = true)
            }
            PhoneForm.Rule -> {
                click("Ещё", last = true)
                click("Регулярные платежи")
                click(RULE, part = true)
            }
            PhoneForm.Account -> {
                click("Счета", last = true)
                click("Наличные")
                click("Ещё действия")
                click("Изменить счёт")
            }
            PhoneForm.NewAccount -> {
                click("Счета", last = true)
                click("Добавить")
                click("Счёт", last = true)
            }
            PhoneForm.Category -> {
                click("Ещё", last = true)
                click("Категории и метки")
                click("Продукты", part = true)
            }
            PhoneForm.NewCategory -> {
                click("Ещё", last = true)
                click("Категории и метки")
                click("Добавить")
                click("Категория", last = true)
            }
            PhoneForm.Goal -> {
                click("Счета", last = true)
                click("Вклад")
                click("Цель")
            }
        }
        frames(60)
    }

    private fun typeInto(form: PhoneForm) {
        when (form) {
            PhoneForm.Operation, PhoneForm.Debt -> click("7", last = true)
            PhoneForm.Rule -> type(RULE, TYPED)
            PhoneForm.Account -> type("Наличные", TYPED)
            PhoneForm.Category -> type("Продукты", TYPED)
            PhoneForm.NewAccount, PhoneForm.NewCategory, PhoneForm.Goal -> type("", TYPED)
        }
    }

    private fun goBack() {
        back.backCompleted()
        frames(60)
    }

    /** Every form, with something typed or not, left by [leave]: which of them asked. */
    private fun asking(typed: Boolean, forms: List<PhoneForm> = PhoneForm.entries, leave: (PhoneForm) -> Unit): List<PhoneForm> = forms.filter { form ->
        scene?.close()
        quickEntries.consume()
        joinLinks.consume()
        show(PHONE)
        open(form)
        check(has(form.title)) { "$form is not open: ${texts()}" }
        if (typed) typeInto(form)
        leave(form)
        frames(60)
        has(QUESTION)
    }

    @Test
    fun `WHEN a phone form with something typed is left by back EXPECT the question`() {
        // Prepare
        seedForms()
        val expected = PhoneForm.entries.toList()

        // Do
        val actual = asking(typed = true) { goBack() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone form nobody touched is left by back EXPECT it closed without a question`() {
        // Prepare
        seedForms()
        val expected = emptyList<PhoneForm>() to emptyList<PhoneForm>()

        // Do
        val stayed = mutableListOf<PhoneForm>()
        val asked = asking(typed = false) { form ->
            goBack()
            // A new operation closes to the feed, whose FAB has the same name.
            if (form != PhoneForm.Operation && form != PhoneForm.Category && form != PhoneForm.NewCategory && has(form.title)) stayed += form
            if (form == PhoneForm.Operation && has("Комментарий")) stayed += form
        }
        val actual = asked to stayed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone form with something typed is left by its header EXPECT the question`() {
        // Prepare
        seedForms()
        val forms = PhoneForm.entries - PhoneForm.Goal - PhoneForm.NewCategory
        val expected = forms

        // Do
        val asked = asking(typed = true, forms) { click(it.header) }
        val actual = asked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tab is pressed over a phone form with something typed EXPECT the question`() {
        // Prepare
        seedForms()
        val forms = listOf(PhoneForm.Account, PhoneForm.NewAccount, PhoneForm.Category)
        val expected = forms

        // Do
        val asked = asking(typed = true, forms) { click("Бюджет", last = true) }
        val actual = asked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a shortcut comes over a phone form with something typed EXPECT the question`() {
        // Prepare
        seedForms()
        val expected = PhoneForm.entries.toList()

        // Do
        val asked = asking(typed = true) { quickEntries.offer(QuickEntry(QuickEntryKind.EXPENSE)) }
        val actual = asked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an invitation link comes over a phone form with something typed EXPECT the question`() {
        // Prepare
        seedForms()
        val expected = PhoneForm.entries.toList()

        // Do
        val asked = asking(typed = true) { joinLinks.offer(JoinLink("https://moneta.test", "code")) }
        val actual = asked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the question over a phone form is answered to stay EXPECT the typed text kept`() {
        // Prepare
        seedForms()
        val forms = PhoneForm.entries - PhoneForm.Operation - PhoneForm.Debt
        val expected = forms

        // Do
        val kept = mutableListOf<PhoneForm>()
        asking(typed = true, forms) { form ->
            goBack()
            click("Остаться")
            frames(60)
            if (TYPED in fields()) kept += form
        }
        val actual = kept.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the question over a phone form is answered not to save EXPECT it closed and nothing typed in it again`() {
        // Prepare
        seedForms()
        val forms = PhoneForm.entries - PhoneForm.Operation - PhoneForm.Debt
        val expected = emptyList<PhoneForm>()

        // Do
        val kept = mutableListOf<PhoneForm>()
        asking(typed = true, forms) { form ->
            goBack()
            click("Не сохранять")
            frames(60)
            if (TYPED in fields()) kept += form
        }
        val actual = kept.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone form is saved EXPECT it closed without a question`() {
        // Prepare
        seedForms()
        val forms = listOf(PhoneForm.Rule, PhoneForm.Account, PhoneForm.NewAccount, PhoneForm.Category)
        val expected = emptyList<PhoneForm>() to emptyList<PhoneForm>()

        // Do
        val open = mutableListOf<PhoneForm>()
        val asked = asking(typed = true, forms) { form ->
            click("Сохранить", last = true)
            frames(120)
            if (TYPED in fields()) open += form
        }
        val actual = asked to open

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the shortcut is let through by the answer EXPECT the new operation of its kind`() {
        // Prepare
        seedForms()
        show(PHONE)
        open(PhoneForm.Rule)
        typeInto(PhoneForm.Rule)
        quickEntries.offer(QuickEntry(QuickEntryKind.INCOME))
        frames(60)
        val expected = true

        // Do
        click("Не сохранять")
        frames(60)
        val actual = has("Сумма дохода") || has("Доход") && has("Комментарий")

        // Check
        assertEquals(expected, actual)
    }
}
