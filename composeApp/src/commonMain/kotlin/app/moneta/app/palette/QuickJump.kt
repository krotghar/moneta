package app.moneta.app.palette

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import app.moneta.app.navigation.sidebarAccounts
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.navigation.EnvelopeDetailsRoute
import app.moneta.feature.backup.settings.ReportForm
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.datetime.YearMonth
import org.koin.compose.koinInject

private val MenuWidth = 560.dp
private const val TOP_SHARE = 0.12f

/**
 * «Перейти или сделать…» over the middle of the window. Composed only while open, so its data is read only then.
 * [onDismiss] comes before [onPick].
 */
@Composable
internal fun QuickJump(actions: ShellActions, onDismiss: () -> Unit, onPick: (PaletteTarget) -> Unit) {
    val budget = koinInject<BudgetService>()
    val categories = koinInject<CategoryRepository>()
    val today = koinInject<TodaySource>()
    val uncategorized by remember { budget.observeUncategorized().map { it.size }.catch { emit(0) } }.collectAsState(0)
    val envelopes by remember { envelopesOfTheMonth(budget, categories, today) }.collectAsState(emptyList())
    // The groups of the side panel, asked with the shell's choice of an account as their click.
    val accounts = sidebarAccounts(selected = null, onAccount = actions.account).flatMap { it.accounts }.map {
        PaletteAccount(it.name, it.amount, it.negative, it.onClick)
    }
    val reportForm = koinInject<ReportForm>()
    val report by produceState(false) { value = reportForm.isAvailable() }
    val groups = paletteGroups(uncategorized, accounts, envelopes, report)

    val entries = groups.flatMap { group ->
        listOf(MtMenuEntry.Header(group.title)) + group.items.map { item ->
            MtMenuEntry.Item(
                text = item.title,
                icon = item.icon,
                trailing = item.trailing,
                trailingError = item.negative,
                keywords = item.keywords,
            ) { onPick(item.target) }
        }
    }

    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val width = with(density) { MenuWidth.toPx() }
    val left = (window.width - width) / 2
    val top = window.height * TOP_SHARE
    Scrim()
    MtAnchoredMenu(Rect(left, top, left + width, top), entries, onDismiss, searchHint = "Перейти или сделать…", width = MenuWidth)
}

/** The dimming of the whole window under the menu; a click on it is a click outside the menu. */
@Composable
private fun Scrim() {
    val window = LocalWindowInfo.current.containerSize
    val size = with(LocalDensity.current) { Modifier.size(window.width.toDp(), window.height.toDp()) }
    val position = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ) = IntOffset.Zero
        }
    }
    Popup(popupPositionProvider = position) { Box(size.background(MonetaTheme.colors.scrim)) }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun envelopesOfTheMonth(budget: BudgetService, categories: CategoryRepository, today: TodaySource): Flow<List<PaletteEnvelope>> =
    today.observeToday()
        .map { YearMonth(it.year, it.month) }
        .distinctUntilChanged()
        .flatMapLatest { month ->
            combine(budget.observeMonth(month), categories.observeCategories(includeArchived = false)) { snapshot, all ->
                val active = (snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active
                val byId = all.associateBy { it.id }
                active?.envelopes.orEmpty().mapNotNull { envelope ->
                    val category = byId[envelope.categoryId] ?: return@mapNotNull null
                    PaletteEnvelope(
                        name = category.name,
                        available = formatAmount(envelope.available.total, AmountSign.Auto),
                        negative = envelope.isOverspent,
                        route = EnvelopeDetailsRoute(category.id.value.toString(), month.toString()),
                        group = category.parentId?.let { byId[it]?.name }.orEmpty(),
                    )
                }
            }
        }
        .catch { emit(emptyList()) }
