package app.moneta.feature.categories.wide

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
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
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.navigation.CategoryEditorRoute
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.categories.di.categoriesModule
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class, InternalComposeUiApi::class)
class WideSectionsTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@WideSectionsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val history = UndoHistory()
    private val application = koinApplication {
        modules(databaseModule(platform), ratesModule, categoriesModule, module { single { history } })
    }
    private val payees = application.koin.get<PayeeRepository>()
    private val categories = application.koin.get<CategoryRepository>()

    private val guard = MtLeaveGuard()
    private var backs = 0
    private var closedStarts = 0
    private var time = 0L
    private val back = DirectNavigationEventInput()
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(back) }
    }
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val life = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private var opened: ImageComposeScene? = null
    private val scene get() = checkNotNull(opened)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        life.registry.currentState = Lifecycle.State.RESUMED
    }

    @AfterTest
    fun tearDown() {
        opened?.close()
        models.viewModelStore.clear()
        Dispatchers.resetMain()
        application.close()
    }

    private val header: MtSectionHeaderSlot = { actions -> MtSectionHeader("Ещё", actions = actions) }

    private fun open(content: @Composable () -> Unit) {
        opened = ImageComposeScene(1440, 800, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides navigation,
                LocalViewModelStoreOwner provides models,
                LocalLifecycleOwner provides life,
                LocalLeaveGuard provides guard,
            ) {
                KoinIsolatedContext(application) {
                    MonetaTheme(darkTheme = false) { MtWindowLayout { MtShortcutRoot { content() } } }
                }
            }
        }
        frames(40)
    }

    private fun frames(count: Int = 24) = repeat(count) {
        time += 16_000_000L
        dispatcher.scheduler.advanceTimeBy(16)
        dispatcher.scheduler.runCurrent()
        scene.render(time)
    }

    private fun <T> read(block: suspend () -> T): T {
        var result: Result<T>? = null
        CoroutineScope(dispatcher).launch { result = runCatching { block() } }
        repeat(20) { dispatcher.scheduler.runCurrent() }
        return checkNotNull(result).getOrThrow()
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun has(text: String) = nodes().any { text in it.strings() }

    private fun row(start: String) = nodes().first { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("$start, ") } && node.size.width > 500
    }.boundsInWindow

    private fun click(at: Offset, button: PointerButton = PointerButton.Primary) {
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = time / 1_000_000)
        listOf(PointerEventType.Press, PointerEventType.Release).forEach { type ->
            scene.sendPointerEvent(
                type, at,
                timeMillis = time / 1_000_000,
                buttons = PointerButtons(
                    isPrimaryPressed = type == PointerEventType.Press && button == PointerButton.Primary,
                    isSecondaryPressed = type == PointerEventType.Press && button == PointerButton.Secondary,
                ),
                button = button,
            )
        }
        frames(30)
    }

    private fun click(text: String) = click(nodes().last { text in it.strings() }.boundsInWindow.center)

    /** The check box at the left of the row of [name]. */
    private fun mark(name: String) = click(Offset(row(name).left + 22f, row(name).center.y))

    private fun press(key: Key, command: Boolean = false) {
        val taken = scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = command))
        if (key == Key.Escape && !taken) back.backCompleted()
        frames(8)
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = command))
        frames()
    }

    private fun focused() = nodes().firstOrNull {
        it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.getOrNull(SemanticsActions.SetText) != null
    }

    private fun type(text: String) {
        checkNotNull(focused()) { "No focused field" }.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
        frames()
    }

    private fun nameField() = nodes().first {
        it.config.getOrNull(SemanticsProperties.EditableText) != null && "Название" in it.strings()
    }

    private fun payeeNames() = read { payees.observePayees().first().map { it.name }.sorted() }

    @Test
    fun `WHEN two marked payees merged and taken back EXPECT one and then both again`() {
        // Prepare
        read { listOf("Shop", "Shop 1").forEach { payees.create(it) } }
        open { PayeesSection(header) }

        // Do
        mark("Shop")
        mark("Shop 1")
        click("Объединить…")
        click(nodes().last { "Shop" in it.strings() }.boundsInWindow.center)
        val merged = payeeNames()
        read { history.undoLast() }
        frames()
        val actual = merged to payeeNames()

        // Check
        assertEquals(listOf("Shop") to listOf("Shop", "Shop 1"), actual)
    }

    @Test
    fun `WHEN Esc pressed in the search EXPECT it cleared and no way back taken`() {
        // Prepare
        read { payees.create("Shop") }
        open {
            androidx.navigationevent.compose.NavigationBackHandler(
                state = androidx.navigationevent.compose.rememberNavigationEventState(androidx.navigationevent.NavigationEventInfo.None),
                onBackCompleted = { backs++ },
            )
            PayeesSection(header)
        }
        press(Key.F, command = true)
        type("zzz")
        val typed = has("Никого не нашлось")

        // Do
        press(Key.Escape)
        val actual = Triple(typed, has("Никого не нашлось"), backs)

        // Check
        assertEquals(Triple(true, false, 0), actual)
    }

    @Test
    fun `WHEN category saved without a name EXPECT the message and the cursor in the name`() {
        // Prepare
        open { CategoriesSection(header, start = CategoryEditorRoute()) }
        click("Цвет 2")

        // Do
        click("Сохранить")
        val actual = has("Введите название") to focused()?.strings()?.contains("Название")

        // Check
        assertEquals(true to true, actual)
    }

    @Test
    fun `WHEN Esc pressed on a changed category form EXPECT the question`() {
        // Prepare
        open { CategoriesSection(header, start = CategoryEditorRoute()) }
        type("Snacks")

        // Do
        press(Key.Escape)
        val actual = has("Есть несохранённые правки")

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN form opened by the route is saved EXPECT the category written and the screen left once`() {
        // Prepare
        open { CategoriesSection(header, start = CategoryEditorRoute(), onStartClosed = { closedStarts++ }) }
        type("Snacks")

        // Do
        click("Сохранить")
        val names = read { categories.observeCategories().first().filter { !it.isSystem }.map { it.name } }
        val actual = names to closedStarts

        // Check
        assertEquals(listOf("Snacks") to 1, actual)
    }

    @Test
    fun `WHEN category deleted from its card EXPECT the card closed and the category back after undo`() {
        // Prepare
        read { categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)) }
        open { CategoriesSection(header) }
        click(row("Food").center)

        // Do
        click("Удалить")
        val closed = !has("Изменить")
        read { history.undoLast() }
        frames()
        val actual = closed to read { categories.observeCategories().first().filter { !it.isSystem }.map { it.name } }

        // Check
        assertEquals(true to listOf("Food"), actual)
    }

    @Test
    fun `WHEN another payee deleted from its menu EXPECT the name typed in the card kept`() {
        // Prepare
        read { listOf("Shop", "Store").forEach { payees.create(it) } }
        open { PayeesSection(header) }
        click(row("Shop").center)
        nameField().config[SemanticsActions.SetText].action?.invoke(AnnotatedString("Shop on the corner"))
        frames()

        // Do
        click(row("Store").center, PointerButton.Secondary)
        click("Удалить")
        val actual = nameField().config[SemanticsProperties.EditableText].text to payeeNames()

        // Check
        assertEquals("Shop on the corner" to listOf("Shop"), actual)
    }

    @Test
    fun `WHEN a payee is marked EXPECT no card opened`() {
        // Prepare
        read { payees.create("Shop") }
        open { PayeesSection(header) }

        // Do
        mark("Shop")
        val actual = has("Выбрано 1") to has("Название")

        // Check
        assertEquals(true to false, actual)
    }
}
