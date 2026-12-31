package app.moneta.feature.operations.entry.debt

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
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
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.TableStand
import app.moneta.feature.operations.table.standToday
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.math.sign
import kotlin.test.assertEquals

private const val GIVE_LABEL = "Даёте в долг"
private const val THEY_RETURN_LABEL = "Вам возвращают"
private const val I_RETURN_LABEL = "Вы возвращаете"

/** Cards, not fields, where there is a keyboard. */
private val AMOUNT_LABELS = setOf(GIVE_LABEL, "Берёте в долг", THEY_RETURN_LABEL, I_RETURN_LABEL)

/** The card over the real repositories, with the guard and the keys the shell gives it. */
@OptIn(InternalComposeUiApi::class)
private class CardScreen(
    private val stand: TableStand,
    payeeId: PayeeId?,
    kind: String?,
    width: Int = 360,
    private val touch: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) : AutoCloseable {
    val saved = mutableListOf<String?>()
    var closed = 0
    var moved = false
    private var time = 0L
    private val guard = MtLeaveGuard()
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val life = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }.also { it.registry.currentState = Lifecycle.State.RESUMED }
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }

    private val scene = ImageComposeScene(width, 1000, Density(1f), coroutineContext = stand.dispatcher) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides navigation,
            LocalViewModelStoreOwner provides models,
            LocalLifecycleOwner provides life,
            LocalLeaveGuard provides guard,
            LocalTouchInput provides touch,
        ) {
            KoinIsolatedContext(stand.application) {
                MonetaTheme(darkTheme = false) {
                    MtShortcutRoot {
                        val scope = rememberCoroutineScope()
                        // What the shell does with Ctrl/Cmd+Z nothing has taken.
                        MtShortcuts { shortcut ->
                            (shortcut == MtShortcut(Key.Z, command = true)).also { if (it) scope.launch { stand.undo.undoLast() } }
                        }
                        if (content != null) {
                            MtWindowLayout { content() }
                        } else {
                            DebtEntryCard(payeeId?.value?.toString(), kind, onClose = { closed++ }, onSaved = { saved += it })
                        }
                    }
                }
            }
        }
    }

    init {
        frames(40)
    }

    fun frames(count: Int = 24) = repeat(count) {
        time += 16_000_000L
        stand.dispatcher.scheduler.advanceTimeBy(16)
        stand.dispatcher.scheduler.runCurrent()
        scene.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    /** The user goes elsewhere: the guard asks, if there is something to lose. */
    fun leave() {
        guard.leave { moved = true }
        frames()
    }

    fun has(text: String): Boolean = nodes().any { text in it.strings() }

    fun hasPart(text: String): Boolean = nodes().any { node -> node.strings().any { text in it } }

    fun selected(text: String): Boolean = nodes().any {
        it.config.getOrNull(SemanticsProperties.Selected) == true && (text in it.strings() || it.children.any { child -> text in child.strings() })
    }

    private fun field(label: String): SemanticsNode = checkNotNull(
        nodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.EditableText) != null &&
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        },
    ) { "No field «$label»: ${nodes().flatMap { it.strings() }}" }

    private fun amountCard(label: String): SemanticsNode = checkNotNull(
        nodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.Focused) != null && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        },
    ) { "No amount «$label»: ${nodes().flatMap { it.strings() }}" }

    fun focused(label: String): Boolean {
        val node = if (!touch && label in AMOUNT_LABELS) amountCard(label) else field(label)
        return node.config.getOrNull(SemanticsProperties.Focused) == true
    }

    /** Replaces the text of the field: typed characters do not reach a field of an offscreen scene. */
    fun type(label: String, text: String, settle: Boolean = true) {
        if (!touch && label in AMOUNT_LABELS) return typeAmount(label, text)
        field(label).config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
        if (settle) frames()
    }

    fun click(text: String) {
        var node: SemanticsNode? = nodes().last { text in it.strings() }
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        checkNotNull(node) { "«$text» is no button" }.config[SemanticsActions.OnClick].action?.invoke()
        frames()
    }

    /** Over what stands there, by the keys. */
    private fun typeAmount(label: String, text: String) {
        amountCard(label).config[SemanticsActions.RequestFocus].action?.invoke()
        frames()
        listOf(KeyEventType.KeyDown, KeyEventType.KeyUp).forEach { scene.sendKeyEvent(KeyEvent(Key.Delete, it)) }
        frames()
        text.filterNot(Char::isWhitespace).forEach { digit(Key.Unknown, it) }
    }

    /** The press alone, without a frame after it. */
    fun digit(key: Key, char: Char) {
        listOf(KeyEventType.KeyDown, KeyEventType.KeyUp).forEach { scene.sendKeyEvent(KeyEvent(key, it, codePoint = char.code)) }
        frames()
    }

    fun down(key: Key, command: Boolean = false) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = command))
    }

    fun enter() {
        down(Key.Enter)
        frames(60)
    }

    fun undo() {
        down(Key.Z, command = true)
        frames(60)
    }

    override fun close() {
        scene.close()
        models.viewModelStore.clear()
    }
}

class DebtEntryCardTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = TableStand()
    private var screen: CardScreen? = null

    @AfterTest
    fun tearDown() {
        screen?.close()
        stand.close()
    }

    private fun card(): AccountId = stand.run { stand.startBudget(); stand.account("Карта") }

    private fun person(name: String = "Арам"): PayeeId = stand.run { stand.payee(name) }

    private fun debt(account: AccountId, person: PayeeId, minor: Long, direction: DebtDirection) {
        stand.run { stand.add(standToday, OperationDetails.Debt(account, minor, direction, person)) }
    }

    private fun show(person: PayeeId?, kind: DebtEntryKind = DebtEntryKind.GIVE, touch: Boolean = false): CardScreen =
        CardScreen(stand, person, kind.name, touch = touch).also { screen = it }

    private fun written(): List<OperationDetails.Debt> = stand.all().map { it.details as OperationDetails.Debt }

    @Test
    fun `WHEN an amount is typed in any form EXPECT exactly it written to the account`() {
        // Prepare
        val account = card()
        val person = person()
        val typed = listOf("1 500", "1500,50", "100+50")
        val expected = listOf(account to 150_000L, account to 150_050L, account to 15_000L)

        // Do
        typed.forEach { text ->
            show(person).run {
                type(GIVE_LABEL, text)
                enter()
                close()
            }
            screen = null
        }
        val actual = written().map { it.accountId to it.amountMinor }

        // Check
        assertEquals(expected.sortedBy { it.second }, actual.sortedBy { it.second })
    }

    @Test
    fun `WHEN an expression is typed EXPECT its result shown`() {
        // Prepare
        card()
        val screen = show(person())

        // Do
        screen.type(GIVE_LABEL, "100+50")
        val total = formatAmount(Money(15_000, CurrencyCode("AMD")), AmountSign.None)
        val actual = screen.has("Станет: мне должны $total")

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN the amount turns unreadable EXPECT nothing written and the cursor at the amount`() {
        // Prepare
        card()
        val screen = show(person(), touch = true)
        screen.type(GIVE_LABEL, "500")
        screen.type(GIVE_LABEL, "12абв")
        val expected = emptyList<OperationDetails.Debt>() to true

        // Do
        screen.save()
        val actual = written() to screen.focused(GIVE_LABEL)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person was merged while the card was open EXPECT them named and the debt written once another is chosen`() {
        // Prepare
        val account = card()
        val gone = person("Арам")
        val other = person("Гор")
        debt(account, other, 700, DebtDirection.GIVEN)
        val screen = show(gone)
        screen.type(GIVE_LABEL, "500")
        stand.run { stand.koin.get<PayeeRepository>().merge(gone, other) }
        screen.frames(60)
        val expected = Triple(true, 1, listOf(other to 700L, other to 50_000L))

        // Do
        screen.enter()
        val named = screen.has("Человек удалён или объединён с другим — выберите заново")
        val before = written().size
        screen.click("Человек")
        screen.click("Гор")
        screen.click("Сохранить")
        screen.frames(60)
        val actual = Triple(named, before, written().map { it.counterpartyId to it.amountMinor }.sortedBy { it.second })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date is unreadable EXPECT nothing written`() {
        // Prepare
        card()
        val screen = show(person(), touch = true)
        screen.type(GIVE_LABEL, "500")
        screen.type("Дата", "31.02")
        val expected = emptyList<OperationDetails.Debt>()

        // Do
        screen.click("Сохранить")
        screen.frames(60)
        val actual = written()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a date is typed and Enter comes at once EXPECT that date written`() {
        // Prepare
        card()
        val screen = show(person(), touch = true)
        screen.type(GIVE_LABEL, "500")
        screen.type("Дата", "24.12", settle = false)
        val expected = listOf(LocalDate(2026, 12, 24))

        // Do
        screen.click("Сохранить")
        screen.frames(60)
        val actual = stand.all().map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN they return a debt EXPECT a received one`() {
        // Prepare
        val account = card()
        val person = person()
        debt(account, person, 50_000, DebtDirection.GIVEN)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(OperationDetails.Debt(account, 20_000, DebtDirection.RECEIVED, person))

        // Do
        screen.type(THEY_RETURN_LABEL, "200")
        screen.enter()
        val actual = written().filter { it.amountMinor == 20_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user returns a debt EXPECT a given one`() {
        // Prepare
        val account = card()
        val person = person()
        debt(account, person, 50_000, DebtDirection.RECEIVED)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(OperationDetails.Debt(account, 20_000, DebtDirection.GIVEN, person))

        // Do
        screen.type(I_RETURN_LABEL, "200")
        screen.enter()
        val actual = written().filter { it.amountMinor == 20_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the name of someone owed is typed as a new person EXPECT the return of the user to them`() {
        // Prepare
        val account = card()
        val person = person()
        debt(account, person, 50_000, DebtDirection.RECEIVED)
        val screen = show(null, DebtEntryKind.RETURN)
        screen.click("Человек")
        screen.click("Новый человек")
        screen.type("Имя", " арам ")
        val expected = listOf(OperationDetails.Debt(account, 20_000, DebtDirection.GIVEN, person))

        // Do
        screen.type(I_RETURN_LABEL, "200")
        screen.enter()
        val actual = written().filter { it.amountMinor == 20_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt of a new person is saved EXPECT the person created and given back`() {
        // Prepare
        card()
        val screen = show(null)
        screen.type("Имя", "Нарек")
        screen.type(GIVE_LABEL, "300")

        // Do
        screen.enter()
        val created = stand.run { stand.koin.get<PayeeRepository>().observePayees().first() }.single()
        val actual = screen.saved.toList() to written().map { it.counterpartyId }

        // Check
        val expected = listOf<String?>(created.id.value.toString()) to listOf(created.id)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed twice EXPECT one operation`() {
        // Prepare
        card()
        val screen = show(person())
        screen.type(GIVE_LABEL, "500")
        val expected = 1

        // Do
        screen.down(Key.Enter)
        screen.down(Key.Enter)
        screen.frames(60)
        val actual = written().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account in another currency is chosen EXPECT the debt in it`() {
        // Prepare
        card()
        val dollars = stand.run { stand.account("Доллары", currency = CurrencyCode("USD")) }
        val screen = show(person())
        screen.type(GIVE_LABEL, "12,5")
        screen.click("Счёт")
        screen.click("Доллары")
        val expected = listOf(dollars to 1_250L)

        // Do
        screen.click("Сохранить")
        screen.frames(60)
        val actual = written().map { it.accountId to it.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl Z follows Enter at once EXPECT this debt taken back and the edit before it kept`() {
        // Prepare
        val account = card()
        val person = person()
        var earlierUndone = false
        stand.run { stand.undo.record("Прежняя правка") { earlierUndone = true } }
        val screen = show(person)
        screen.type(GIVE_LABEL, "500")
        val expected = 0 to false

        // Do
        screen.down(Key.Enter)
        screen.undo()
        val actual = written().size to earlierUndone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl Z follows a save with the card gone EXPECT this debt taken back`() {
        // Prepare
        card()
        val person = person()
        var earlierUndone = false
        stand.run { stand.undo.record("Прежняя правка") { earlierUndone = true } }
        show(person).run {
            type(GIVE_LABEL, "500")
            enter()
            close()
        }
        screen = null
        check(written().size == 1)
        val expected = 0 to false

        // Do
        stand.run { stand.undo.undoLast() }
        val actual = written().size to earlierUndone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl Z follows Enter for a new person EXPECT the edit before kept`() {
        // Prepare
        card()
        var earlierUndone = false
        stand.run { stand.undo.record("Прежняя правка") { earlierUndone = true } }
        val screen = show(null)
        screen.type("Имя", "Нарек")
        screen.type(GIVE_LABEL, "300")

        // Do
        screen.down(Key.Enter)
        screen.undo()
        val actual = earlierUndone

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN opened from a person who owes dollars EXPECT the return on the dollar account`() {
        // Prepare
        card()
        val dollars = stand.run { stand.account("Доллары", currency = CurrencyCode("USD")) }
        val person = person()
        debt(dollars, person, 5_000, DebtDirection.GIVEN)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(OperationDetails.Debt(dollars, 2_000, DebtDirection.RECEIVED, person))

        // Do
        screen.type(THEY_RETURN_LABEL, "20")
        screen.enter()
        val actual = written().filter { it.amountMinor == 2_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the untouched card with a picked account is closed by the cross EXPECT it closed without a question`() {
        // Prepare
        card()
        val dollars = stand.run { stand.account("Доллары", currency = CurrencyCode("USD")) }
        val person = person()
        debt(dollars, person, 5_000, DebtDirection.GIVEN)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = 1

        // Do
        screen.click("Закрыть")
        val actual = screen.closed

        // Check
        assertEquals(expected, actual)
    }

    private fun dollars(archived: Boolean = false): AccountId = stand.run {
        stand.koin.get<AccountRepository>()
            .create(AccountInput("Доллары", AccountType.CARD, CurrencyCode("USD"), true, archived, 0, LocalDate(2026, 1, 1), null))
    }

    private fun balance(account: AccountId): Long = stand.run {
        stand.koin.get<AccountRepository>().observeBalances(null).first().first { it.accountId == account }.balance.amountMinor
    }

    /** What [act] has written: the direction, the account and the way its balance has moved. */
    private fun written(accounts: List<AccountId>, act: () -> Unit): List<Triple<DebtDirection, AccountId, Int>> {
        val before = accounts.associateWith(::balance)
        val known = stand.all().map { it.id }.toSet()
        act()
        return stand.all().filter { it.id !in known }.map {
            val debt = it.details as OperationDetails.Debt
            Triple(debt.direction, debt.accountId, (balance(debt.accountId) - before.getValue(debt.accountId)).sign)
        }
    }

    private fun CardScreen.choose(account: String) {
        click("Счёт")
        click(account)
    }

    private fun CardScreen.save() {
        click("Сохранить")
        frames(60)
    }

    @Test
    fun `WHEN the user returns dollars from a dram account EXPECT money going out`() {
        // Prepare
        val drams = card()
        val dollars = dollars()
        val person = person()
        debt(dollars, person, 10_000, DebtDirection.RECEIVED)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(Triple(DebtDirection.GIVEN, drams, -1))

        // Do
        val actual = written(listOf(drams, dollars)) {
            screen.choose("Карта")
            screen.type(I_RETURN_LABEL, "40000")
            screen.save()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN they return dollars to a dram account EXPECT money coming in`() {
        // Prepare
        val drams = card()
        val dollars = dollars()
        val person = person()
        debt(dollars, person, 10_000, DebtDirection.GIVEN)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(Triple(DebtDirection.RECEIVED, drams, 1))

        // Do
        val actual = written(listOf(drams, dollars)) {
            screen.choose("Карта")
            screen.type(THEY_RETURN_LABEL, "40000")
            screen.save()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account of another currency is chosen EXPECT the return of the button kept`() {
        // Prepare
        card()
        val dollars = dollars()
        val person = person()
        debt(dollars, person, 10_000, DebtDirection.RECEIVED)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = true

        // Do
        screen.choose("Карта")
        val actual = screen.selected("Вернул")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account does not close the debt EXPECT the card saying so`() {
        // Prepare
        card()
        val dollars = dollars()
        val person = person()
        debt(dollars, person, 10_000, DebtDirection.RECEIVED)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = true

        // Do
        screen.choose("Карта")
        val debt = formatAmount(Money(10_000, CurrencyCode("USD")), AmountSign.None)
        val actual = screen.hasPart("Долг $debt так не закроется — выберите счёт «Доллары»")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt was returned in drams once EXPECT the next return still of the user`() {
        // Prepare
        val drams = card()
        val dollars = dollars()
        val person = person()
        // The older debt: it says whose the return is.
        stand.run { stand.add(LocalDate(2026, 11, 1), OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person)) }
        debt(drams, person, 4_000_000, DebtDirection.GIVEN)
        val screen = show(person, DebtEntryKind.RETURN)
        screen.choose("Карта")
        val expected = listOf(Triple(DebtDirection.GIVEN, drams, -1))

        // Do
        val actual = written(listOf(drams, dollars)) {
            screen.type(I_RETURN_LABEL, "500")
            screen.save()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no account is in the currency of the debt EXPECT the money going the same way`() {
        // Prepare
        val drams = card()
        val dollars = dollars(archived = true)
        val person = person()
        debt(dollars, person, 10_000, DebtDirection.RECEIVED)
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(Triple(DebtDirection.GIVEN, drams, -1))

        // Do
        val actual = written(listOf(drams)) {
            screen.type(I_RETURN_LABEL, "40000")
            screen.save()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN they owe dollars and the user owes drams EXPECT their return coming in dollars`() {
        // Prepare
        val drams = card()
        val dollars = dollars()
        val person = person()
        debt(dollars, person, 10_000, DebtDirection.GIVEN)
        debt(drams, person, 50_000, DebtDirection.RECEIVED)
        stand.run { stand.koin.get<DefaultAccountPreference>().set(drams) }
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(Triple(DebtDirection.RECEIVED, dollars, 1))

        // Do
        val actual = written(listOf(drams, dollars)) {
            screen.type(THEY_RETURN_LABEL, "20")
            screen.save()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account is picked at opening EXPECT the typed amount written in its currency`() {
        // Prepare
        val drams = card()
        val dollars = dollars()
        val person = person()
        debt(drams, person, 50_000, DebtDirection.RECEIVED)
        stand.run { stand.koin.get<DefaultAccountPreference>().set(dollars) }
        val screen = show(person, DebtEntryKind.RETURN)
        val expected = listOf(OperationDetails.Debt(drams, 2_000, DebtDirection.GIVEN, person))

        // Do
        screen.type(I_RETURN_LABEL, "20")
        screen.enter()
        val actual = written().filter { it.amountMinor == 2_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is cancelled while the debt is written EXPECT it kept until the answer`() {
        // Prepare
        card()
        val screen = show(person())
        screen.type(GIVE_LABEL, "500")
        val expected = 0 to 1

        // Do
        screen.down(Key.Enter)
        screen.click("Отмена")
        screen.frames(60)
        val actual = screen.closed to screen.saved.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a typed debt is saved from the question on leaving EXPECT the form closed once and the move made`() {
        // Prepare
        card()
        val screen = show(person())
        screen.type(GIVE_LABEL, "500")
        screen.leave()
        val expected = Triple(1, 1, true)

        // Do
        screen.click("Сохранить")
        screen.frames(60)
        val actual = Triple(written().size, screen.closed, screen.moved)

        // Check
        assertEquals(expected, actual)
    }

    /** Fails [PayeeRepository.findByName] while [fails] says so. */
    private fun breakPayees(fails: suspend () -> Boolean) {
        val real = stand.koin.get<PayeeRepository>()
        val broken = object : PayeeRepository by real {
            override suspend fun findByName(name: String): PayeeId? {
                check(!fails()) { "The disk is broken" }
                return real.findByName(name)
            }
        }
        stand.koin.loadModules(listOf(module { single<PayeeRepository> { broken } }), allowOverride = true)
    }

    @Test
    fun `WHEN the accounts come after the form is ready EXPECT the account given to the form and not the default one`() {
        // Prepare
        val given = stand.run { stand.account("Наличные") }
        stand.run { stand.koin.get<DefaultAccountPreference>().set(card()) }
        val gate = CompletableDeferred<Unit>()
        val real = stand.koin.get<AccountRepository>()
        var calls = 0
        val late = object : AccountRepository by real {
            // The first to ask is the view model.
            override fun observeAccounts(includeArchived: Boolean) = if (calls++ == 0) {
                real.observeAccounts(includeArchived)
            } else {
                flow {
                    gate.await()
                    emitAll(real.observeAccounts(includeArchived))
                }
            }
        }
        stand.koin.loadModules(listOf(module { single<AccountRepository> { late } }), allowOverride = true)
        val prefill = DebtPrefill("500", standToday, given.value.toString())
        val person = person().value.toString()
        val screen = CardScreen(stand, null, null) { DebtEntryCard(person, null, {}, {}, prefill) }.also { screen = it }
        val expected = listOf(given to 50_000L)

        // Do
        gate.complete(Unit)
        screen.frames(60)
        screen.save()
        val actual = written().map { it.accountId to it.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the database fails on a new person EXPECT the failure said and the next save working`() {
        // Prepare
        card()
        var broken = true
        breakPayees { broken }
        val screen = show(null)
        screen.type("Имя", "Нарек")
        screen.type(GIVE_LABEL, "300")
        val expected = true to 1

        // Do
        screen.save()
        val said = screen.has("Не удалось сохранить долг")
        broken = false
        screen.save()
        val actual = said to written().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person cannot be read after the save EXPECT the form answered without them`() {
        // Prepare
        card()
        breakPayees { stand.operations.observeOperations().first().isNotEmpty() }
        val screen = show(null)
        screen.type("Имя", "Нарек")
        screen.type(GIVE_LABEL, "300")
        val expected = listOf<String?>(null)

        // Do
        screen.save()
        val actual = screen.saved.toList()

        // Check
        assertEquals(expected, actual)
    }

    private fun hostSaves(width: Int): Boolean {
        card()
        val person = person()
        val navigator = object : Navigator {
            override fun navigateTo(route: Route) = Unit
            override fun navigateBack() = Unit
        }
        val screen = CardScreen(stand, null, null, width) { DebtEntryHost(navigator, person.value.toString(), "GIVE") }
            .also { screen = it }
        if (width >= 840) screen.digit(Key.Five, '5') else screen.click("5")
        screen.click("Сохранить")
        screen.frames(60)
        check(written().size == 1)
        return stand.undo.notice.value != null
    }

    @Test
    fun `WHEN the full screen debt is saved on a wide window EXPECT its undo step`() {
        // Prepare
        val expected = true

        // Do
        val actual = hostSaves(1280)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the full screen debt is saved on a phone EXPECT no undo step`() {
        // Prepare
        val expected = false

        // Do
        val actual = hostSaves(390)

        // Check
        assertEquals(expected, actual)
    }
}
