package app.moneta.feature.accounts.list

import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountId
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.accounts.WideStand
import app.moneta.feature.accounts.navigation.AccountsSlots
import org.koin.compose.KoinIsolatedContext
import org.koin.compose.viewmodel.koinViewModel

private object NoNavigator : Navigator {
    override fun navigateTo(route: Route) = Unit
    override fun navigateBack() = Unit
}

/**
 * «Счета» of [stand] offscreen, [width] dp wide (density 1). Without [whole] the table stands beside a card that only
 * remembers what it was asked to show; with it the whole screen is there, opened on that.
 */
@OptIn(InternalComposeUiApi::class)
internal class AccountsStandScreen(private val stand: WideStand, width: Int, whole: AccountsDetail?) : AutoCloseable {
    private var time = 0L
    private var window by mutableStateOf(width)
    private var card: MtCardState<AccountsDetail>? = null
    val opened = mutableListOf<AccountId>()
    private val guard = MtLeaveGuard()
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val life = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }.also { it.registry.currentState = Lifecycle.State.RESUMED }

    private val scene = ImageComposeScene(width, 800, Density(1f), coroutineContext = stand.dispatcher) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides navigation,
            LocalViewModelStoreOwner provides models,
            LocalLifecycleOwner provides life,
            LocalLeaveGuard provides guard,
        ) {
            KoinIsolatedContext(stand.application) {
                MonetaTheme(darkTheme = false) {
                    MtWindowLayout(Modifier.width(window.dp)) {
                        MtShortcutRoot {
                            val slots = AccountsSlots(openOperations = { opened += it })
                            if (whole != null) {
                                AccountsScreen(NoNavigator, initialDetail = whole, slots = slots)
                            } else {
                                val state by koinViewModel<AccountsViewModel>().state.collectAsState()
                                val shown = rememberMtCardState(AccountsDetailSaver)
                                card = shown
                                MtCardLayout(
                                    state = shown,
                                    main = { AccountsTable(state, shown, NoNavigator, slots) },
                                    card = { Text("card") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val shown: AccountsDetail? get() = card?.shown

    init {
        frames(60)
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

    fun has(text: String): Boolean = nodes().any { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
    }

    /** A click at the left of the row of the account, clear of a card lying over the table; a few frames follow. */
    fun clickRow(name: String) {
        val row = checkNotNull(
            nodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("$name, ") }
            },
        ) { "No row «$name»" }.boundsInWindow
        val at = Offset(row.left + 100, row.center.y)
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = time / 1_000_000)
        listOf(PointerEventType.Press, PointerEventType.Release).forEach { type ->
            scene.sendPointerEvent(
                type, at,
                timeMillis = time / 1_000_000,
                buttons = PointerButtons(isPrimaryPressed = type == PointerEventType.Press),
                button = PointerButton.Primary,
            )
        }
        frames(6)
    }

    fun press(key: Key) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        frames(4)
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        frames(4)
    }

    fun showCard(detail: AccountsDetail) {
        card?.show(detail)
        frames()
    }

    fun close(card: Boolean) {
        frames(40)
        if (card) this.card?.close()
        frames()
    }

    fun resize(width: Int) {
        window = width
        frames(60)
    }

    override fun close() {
        scene.close()
        models.viewModelStore.clear()
    }
}
