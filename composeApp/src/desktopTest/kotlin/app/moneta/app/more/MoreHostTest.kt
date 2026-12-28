package app.moneta.app.more

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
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
import app.moneta.app.navigation.QuickEntryInbox
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.TodaySource
import app.moneta.core.rates.di.ratesModule
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.di.syncModule
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

private const val WIDE = 1440
private const val PHONE = 390
private const val AWAIT_MILLIS = 20_000L
private const val QUESTION = "Есть несохранённые правки"
private val day = LocalDate(2026, 12, 1)

@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class MoreHostTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val dispatcher = StandardTestDispatcher()
    private val quickEntries = QuickEntryInbox()
    private val joinLinks = JoinLinkInbox()
    private lateinit var application: KoinApplication
    private var scene: ImageComposeScene? = null
    private val stores = mutableListOf<ViewModelStore>()
    private var time = 0L

    @BeforeTest
    fun setUp() {
        // Unconfined: the lifecycle asks `Main` for its thread and waits for the answer.
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = this@MoreHostTest.dispatcher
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
        await("the panel") { has("Ещё") }
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene?.semanticsOwners.orEmpty().flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun texts(): List<String> = nodes().flatMap { it.strings() }

    private fun has(text: String): Boolean = text in texts()

    private fun click(text: String) {
        await("«$text»") { has(text) }
        val bounds = nodes().first { node -> node.strings().any { it == text } }.boundsInWindow
        val at = bounds.center
        scene?.sendPointerEvent(PointerEventType.Move, at)
        scene?.sendPointerEvent(PointerEventType.Press, at)
        scene?.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    private fun selectedTab(): String? {
        fun labels(node: SemanticsNode): List<String> = node.strings() + node.children.flatMap(::labels)
        val tabs = MoreTab.entries.map { it.title }
        return nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
            .flatMap(::labels).firstOrNull { it in tabs }
    }

    /** A new rule with an amount typed into its form, on the tab of the recurring ones. */
    private fun typedRule() {
        click("Ещё")
        click("Регулярные")
        click("Новая регулярная")
        await("the form") { nodes().any { it.config.getOrNull(SemanticsActions.SetText) != null } }
        // The first field is the amount.
        nodes().firstNotNullOf { it.config.getOrNull(SemanticsActions.SetText)?.action }.invoke(AnnotatedString("700"))
        frames()
    }

    @Test
    fun `WHEN a tab is asked from outside EXPECT it is opened`() {
        // Prepare
        show(WIDE)
        click("Ещё")
        await("the tabs") { selectedTab() != null }
        val expected = MoreTab.Payees.title

        // Do
        application.koin.get<MoreRequests>().open(MoreTab.Payees)
        frames()
        val actual = selectedTab()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another tab is clicked over a typed form EXPECT the question before the move`() {
        // Prepare
        show(WIDE)
        typedRule()
        val expected = listOf(true to MoreTab.Recurring.title, false to MoreTab.Currencies.title)

        // Do
        click(MoreTab.Currencies.title)
        val asked = has(QUESTION) to selectedTab()
        click("Не сохранять")
        val actual = listOf(asked, has(QUESTION) to selectedTab())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more is opened EXPECT tabs on a wide window and the list on a phone`() {
        // Prepare
        val expected = listOf(true to false, false to true)

        // Do
        val actual = listOf(WIDE, PHONE).map { width ->
            scene?.close()
            show(width)
            click("Ещё")
            await("more") { has("Категории и метки") || has("Категории и группы") }
            has("Категории и метки") to has("Категории и группы")
        }

        // Check
        assertEquals(expected, actual)
    }
}
