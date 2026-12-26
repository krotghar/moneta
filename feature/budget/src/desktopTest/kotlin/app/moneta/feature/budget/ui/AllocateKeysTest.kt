package app.moneta.feature.budget.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateGroupHeader
import app.moneta.feature.budget.state.AllocateRow
import app.moneta.feature.budget.state.AllocateUiState
import app.moneta.feature.budget.state.BudgetNames
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeUi
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val month = YearMonth(2026, 12)
private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000002"))
private val visual = CategoryVisual("home", CategoryColor.entries.first())
private val nothing = Figure(Money(0, AMD), emptyList())
private val lunch = EnvelopeUi(food, "Обед", home, false, false, null, nothing, nothing, null, null, false, false, visual)

@OptIn(InternalComposeUiApi::class)
class AllocateKeysTest {
    private val outside = FocusRequester()
    private val taken = mutableListOf<MtShortcut>()
    private val allocated = mutableListOf<Pair<CategoryId, Long>>()
    private var time = 0L

    private val state = AllocateUiState.Ready(
        month = month,
        previousMonth = YearMonth(2026, 11),
        mainCurrency = AMD,
        free = Money(0, AMD),
        items = listOf(
            AllocateGroupHeader(home, "Дом", visual, Money(0, AMD)),
            AllocateRow(food, "Еда", visual, Money(0, AMD), Money(0, AMD), null),
        ),
    )
    private val budget = BudgetUiState.Ready(
        month = month,
        startMonth = month,
        mainCurrency = AMD,
        isBeforeStart = false,
        free = null,
        // A group with a subcategory: its breakdown has a row that opens the subcategory and disappears with that.
        groups = listOf(
            EnvelopeGroupUi(home, "Дом", listOf(lunch), true, visual, null, Money(0, AMD), Money(0, AMD), Money(0, AMD), emptyList(), Money(0, AMD)),
        ),
        envelopes = listOf(lunch),
        warnings = emptyList(),
        names = BudgetNames(emptyMap(), emptyMap()),
    )
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }

    private val scene = ImageComposeScene(1440, 900, Density(1f)) {
        CompositionLocalProvider(
            LocalWindowLayout provides WindowLayout(1440.dp, 900.dp),
            LocalLeaveGuard provides MtLeaveGuard(),
            LocalViewModelStoreOwner provides models,
            LocalNavigationEventDispatcherOwner provides navigation,
        ) {
            MonetaTheme(darkTheme = false) {
                MtShortcutRoot {
                    MtShortcuts { taken.add(it) }
                    Column {
                        Box(Modifier.size(20.dp).focusRequester(outside).focusable())
                        AllocateScreen(state, budget, null, { id, amount -> allocated += id to amount }, onPin = {}, onClose = {})
                    }
                }
            }
        }
    }

    @AfterTest
    fun tearDown() = scene.close()

    private fun frames() = repeat(12) {
        time += 16_000_000L
        scene.render(time)
    }

    private fun focusOutside() {
        frames()
        outside.requestFocus()
        frames()
    }

    private fun digit() {
        scene.sendKeyEvent(KeyEvent(Key.Five, KeyEventType.KeyDown, codePoint = '5'.code))
        frames()
    }

    private fun click(description: String) {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        val node = scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
            .first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == description } == true }
        val at = Offset(node.boundsInWindow.center.x, node.boundsInWindow.center.y)
        scene.sendPointerEvent(PointerEventType.Move, at)
        scene.sendPointerEvent(PointerEventType.Press, at)
        scene.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    @Test
    fun `WHEN the focus left the amounts EXPECT a digit not given to the shell`() {
        // Prepare
        focusOutside()
        val expected = emptyList<MtShortcut>()

        // Do
        digit()
        val actual = taken.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another breakdown is opened from a breakdown EXPECT digits back in the amount`() {
        // Prepare
        frames()
        click("Дом")
        click("Обед")
        val expected = listOf(food to 500L)

        // Do
        digit()
        val actual = allocated.toList()

        // Check
        assertEquals(expected, actual)
    }
}
