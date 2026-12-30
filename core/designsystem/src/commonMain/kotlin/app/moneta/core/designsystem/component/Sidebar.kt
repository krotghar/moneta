package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlinx.coroutines.delay

/** An account of [MtSidebar]; [amount] is ready to show, [negative] paints it red. */
@Immutable
data class MtSidebarAccount(
    val name: String,
    val amount: String,
    val onClick: () -> Unit,
    val negative: Boolean = false,
    val selected: Boolean = false,
)

/** A block of accounts with its total: «В бюджете», «Вне бюджета». */
@Immutable
data class MtSidebarGroup(val title: String, val total: String, val accounts: List<MtSidebarAccount>)

/** The state of sync at the bottom of [MtSidebar]; [busy] turns a spinner in place of [icon]. */
@Immutable
data class MtSidebarSync(
    val icon: String,
    val text: String,
    val busy: Boolean = false,
    val error: Boolean = false,
    val onClick: (() -> Unit)? = null,
)

private val NavShape = RoundedCornerShape(9.dp)
private val AccountShape = RoundedCornerShape(7.dp)

/**
 * Side panel of the wide layout: the new operation, the sections ([items], their badges and dots), the accounts and
 * sync. Its width follows [WideSize]; on [WideSize.Compact] only the icons are left.
 */
@Composable
fun MtSidebar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    actionText: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    actionKey: String? = null,
    groups: List<MtSidebarGroup> = emptyList(),
    sync: MtSidebarSync? = null,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
) {
    val size = LocalWindowLayout.current.size ?: WideSize.Compact
    val compact = size == WideSize.Compact
    val colors = MonetaTheme.colors
    Row(
        modifier
            .fillMaxHeight()
            .background(colors.surfaceContainerLow)
            .windowInsetsPadding(windowInsets),
    ) {
        Column(
            Modifier
                .width(size.sidebarWidth - 1.dp)
                .fillMaxHeight()
                .padding(start = if (compact) 8.dp else 10.dp, end = if (compact) 8.dp else 10.dp, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!compact) Logo()
            ActionButton(actionText, actionKey?.takeIf { size >= WideSize.Large }, compact, onAction)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items.forEachIndexed { index, item ->
                    Section(item, index == selectedIndex, compact) { onSelect(index) }
                }
            }
            if (compact) {
                Spacer(Modifier.weight(1f))
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groups.forEach { group ->
                        GroupHeader(group)
                        group.accounts.forEach { Account(it) }
                    }
                }
            }
            if (sync != null) Sync(sync, compact)
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.surfaceContainerHighest))
    }
}

@Composable
private fun Logo() {
    val colors = MonetaTheme.colors
    Text(
        buildAnnotatedString {
            append("moneta")
            withStyle(SpanStyle(color = colors.primary)) { append(".") }
        },
        Modifier.padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
        style = MonetaTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
        color = colors.onSurface,
    )
}

@Composable
private fun ActionButton(text: String, key: String?, compact: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Hinted(text.takeIf { compact }) { hover ->
        Row(
            Modifier
                .padding(bottom = 10.dp)
                .fillMaxWidth()
                .height(denseHeight(38.dp))
                .clip(MtShapes.md)
                .background(colors.primary)
                .hoverable(hover)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { if (compact) contentDescription = text }
                .padding(horizontal = if (compact) 0.dp else 14.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, if (compact) Alignment.CenterHorizontally else Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon("add", size = 18.dp, tint = colors.onPrimary)
            if (!compact) {
                Text(
                    text,
                    Modifier.weight(1f),
                    style = MonetaTheme.typography.labelLarge,
                    color = colors.onPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (key != null && !LocalTouchInput.current) KeyHint(key, colors.onPrimary)
            }
        }
    }
}

@Composable
private fun Section(item: NavItem, selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val content = if (selected) colors.onSecondaryContainer else colors.onSurface
    val description = item.badgeDescription?.let { "${item.label} — $it" } ?: item.label.takeIf { compact }
    Hinted(item.label.takeIf { compact }) { hover ->
        Box(
            Modifier
                .fillMaxWidth()
                .height(denseHeight(34.dp))
                .clip(NavShape)
                .background(if (selected) colors.secondaryContainer else Color.Transparent)
                .hoverable(hover)
                .selectable(selected = selected, role = Role.Tab, onClick = onClick)
                .semantics { description?.let { contentDescription = it } },
        ) {
            Row(
                Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = if (compact) 0.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, if (compact) Alignment.CenterHorizontally else Alignment.Start),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon(item.icon, size = 20.dp, filled = selected, tint = content)
                if (!compact) {
                    Text(
                        item.label,
                        Modifier.weight(1f),
                        style = MonetaTheme.typography.bodyMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                        color = content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Badge(item)
                }
            }
            if (compact) Box(Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp)) { Badge(item) }
        }
    }
}

@Composable
private fun Badge(item: NavItem) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    if (item.plannedCount > 0) {
        Box(
            Modifier
                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                .background(extended.planned, CircleShape)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (item.plannedCount > 99) "99+" else item.plannedCount.toString(),
                style = MonetaTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
                color = extended.onPlanned,
            )
        }
    } else if (item.badge != NavBadge.None) {
        val color = when (item.badge) {
            NavBadge.Error -> colors.error
            NavBadge.Warning -> extended.budgetWarn
            else -> extended.budgetOk
        }
        Box(Modifier.size(8.dp).background(color, CircleShape))
    }
}

@Composable
private fun GroupHeader(group: MtSidebarGroup) {
    val colors = MonetaTheme.colors
    val style = MonetaTheme.typography.bodySmall.copy(fontSize = 12.sp)
    // The total goes under the title when both do not fit.
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            group.title,
            Modifier.alignByBaseline(),
            style = style,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // The currency glyph comes from a fallback font, which shifts the line box.
        Text(
            withCurrencyGlyphs(group.total),
            Modifier.weight(1f).alignByBaseline(),
            textAlign = TextAlign.End,
            style = style.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun Account(account: MtSidebarAccount) {
    val colors = MonetaTheme.colors
    val content = if (account.selected) colors.onSecondaryContainer else colors.onSurface
    val style = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.sp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(denseHeight(28.dp))
            .clip(AccountShape)
            .background(if (account.selected) colors.secondaryContainer else Color.Transparent)
            .selectable(selected = account.selected, role = Role.Button, onClick = account.onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(account.name, Modifier.weight(1f), style = style, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            withCurrencyGlyphs(account.amount),
            style = style.copy(fontFeatureSettings = "tnum"),
            color = if (account.negative) colors.error else content,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun Sync(sync: MtSidebarSync, compact: Boolean) {
    val colors = MonetaTheme.colors
    val content = if (sync.error) colors.onErrorContainer else colors.onSurfaceVariant
    val onClick = sync.onClick
    Hinted(sync.text.takeIf { compact }) { hover ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = denseHeight(34.dp))
                .clip(NavShape)
                .background(if (sync.error) colors.errorContainer else Color.Transparent)
                .hoverable(hover)
                .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
                .semantics(mergeDescendants = true) { if (compact) contentDescription = sync.text }
                .padding(horizontal = if (compact) 0.dp else 10.dp, vertical = if (sync.error) 7.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, if (compact) Alignment.CenterHorizontally else Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sync.busy) {
                CircularProgressIndicator(Modifier.size(18.dp), color = content, strokeWidth = 2.dp)
            } else {
                MtIcon(sync.icon, size = 18.dp, tint = content)
            }
            if (!compact) {
                Text(sync.text, style = MonetaTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = content)
            }
        }
    }
}

private const val HINT_DELAY_MILLIS = 500L

/** [text] beside [content] while the mouse rests on it: what an icon without a label means. `null` — no hint. */
@Composable
private fun Hinted(text: String?, content: @Composable (MutableInteractionSource) -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) {
        if (hovered) delay(HINT_DELAY_MILLIS)
        shown = hovered
    }
    Box {
        content(hover)
        if (text != null && shown) {
            val colors = MonetaTheme.colors
            Popup(popupPositionProvider = BesideAnchor) {
                Text(
                    text,
                    Modifier
                        .shadow(8.dp, AccountShape)
                        .clip(AccountShape)
                        .background(colors.inverseSurface)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.inverseOnSurface,
                )
            }
        }
    }
}

private object BesideAnchor : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(anchorBounds.right + 8, anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2)
}
