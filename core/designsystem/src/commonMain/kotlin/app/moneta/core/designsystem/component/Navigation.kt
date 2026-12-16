package app.moneta.core.designsystem.component

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.background
import app.moneta.core.designsystem.theme.Elevation
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing

/**
 * Switch of 2–4 mutually exclusive options, e.g. «Расход / Доход / Перевод». 32 high — more compact than
 * the M3 default so it does not take space from the entry. Labels are one word; with longer ones («Среднее 3 мес.»)
 * [showCheck] = false drops the check mark of the selected option, as the analytics segments on the canvas.
 * [widthByContent] — segments take the width of their label instead of equal shares, for long labels with a counter.
 */
@Composable
fun MtSegmentedButton(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showCheck: Boolean = true,
    widthByContent: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val measurer = rememberTextMeasurer()
    val labelStyle = MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp)
    Row(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(MtShapes.full)
            .border(1.dp, colors.outline, MtShapes.full)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, label ->
            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outline))
            val selected = index == selectedIndex
            Row(
                Modifier
                    .weight(if (widthByContent) measurer.measure(label, labelStyle).size.width.toFloat().coerceAtLeast(1f) else 1f)
                    .fillMaxHeight()
                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(index) })
                    .padding(horizontal = Spacing.space2),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space1, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val content = if (selected) colors.onSecondaryContainer else colors.onSurface
                if (selected && showCheck) MtIcon("check", size = 16.dp, tint = content)
                Text(
                    label,
                    style = labelStyle,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Dot at the top right of a [NavItem] icon: [Error] is red (something waits for the user), [Warning] is
 * `budget-warn` (something to fix soon), [Positive] is green.
 */
enum class NavBadge { None, Error, Warning, Positive }

/**
 * Item of [MtNavigationBar]: label and a Material Symbols icon name (filled when selected). [badge] puts a dot
 * at the top right of the icon; [badgeDescription] is read by TalkBack after the label.
 */
data class NavItem(
    val label: String,
    val icon: String,
    val badge: NavBadge = NavBadge.None,
    val badgeDescription: String? = null,
    val plannedCount: Int = 0,
)

/** Bottom navigation of the sections (narrow window); the active one gets a 64×32 indicator and a filled icon. */
@Composable
fun MtNavigationBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MonetaTheme.colors.surfaceContainer)
            .windowInsetsPadding(windowInsets)
            .height(80.dp)
            .padding(top = Spacing.space3, bottom = Spacing.space4)
            .selectableGroup(),
    ) {
        items.forEachIndexed { index, item ->
            NavBarItem(item, index == selectedIndex, onClick = { onSelect(index) })
        }
    }
}

/**
 * Side navigation of a wide window ([isWideLayout]): the same [items] and badges as [MtNavigationBar], one under
 * another, 80 wide. [header] stands above the items — the place of the screen-wide FAB.
 */
@Composable
fun MtNavigationRail(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    windowInsets: WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
) {
    Column(
        modifier
            .fillMaxHeight()
            .background(MonetaTheme.colors.surfaceContainer)
            .windowInsetsPadding(windowInsets)
            .width(80.dp)
            .verticalScroll(rememberScrollState())
            .padding(top = Spacing.space6, bottom = Spacing.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (header != null) {
            header()
            Spacer(Modifier.height(Spacing.space8))
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            items.forEachIndexed { index, item ->
                NavItemColumn(item, index == selectedIndex, onClick = { onSelect(index) }, Modifier.width(80.dp), indicatorWidth = 56.dp)
            }
        }
    }
}

@Composable
private fun RowScope.NavBarItem(item: NavItem, selected: Boolean, onClick: () -> Unit) {
    NavItemColumn(item, selected, onClick, Modifier.weight(1f), indicatorWidth = 64.dp)
}

/** Icon in its selection indicator with the badge, label under it: one item of the bar or the rail. */
@Composable
private fun NavItemColumn(item: NavItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier, indicatorWidth: Dp) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { item.badgeDescription?.let { contentDescription = "${item.label} — $it" } },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Box(
            Modifier
                .size(width = indicatorWidth, height = 32.dp)
                .clip(MtShapes.full)
                .background(if (selected) colors.secondaryContainer else Color.Transparent)
                .indication(interaction, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            MtIcon(
                item.icon,
                filled = selected,
                tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
            if (item.plannedCount > 0) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .offset(x = 14.dp, y = (-9).dp)
                        .background(colors.surfaceContainer, CircleShape)
                        .padding(2.dp)
                        .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                        .background(MonetaTheme.extendedColors.planned, CircleShape)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (item.plannedCount > 99) "99+" else item.plannedCount.toString(),
                        style = MonetaTheme.typography.labelSmall,
                        color = colors.onTertiary,
                    )
                }
            } else if (item.badge != NavBadge.None) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .offset(x = 8.dp, y = (-8).dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when (item.badge) {
                                NavBadge.Error -> colors.error
                                NavBadge.Warning -> MonetaTheme.extendedColors.budgetWarn
                                else -> MonetaTheme.extendedColors.budgetOk
                            },
                        ),
                )
            }
        }
        Text(
            item.label,
            style = MonetaTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            modifier = if (item.badgeDescription != null) Modifier.clearAndSetSemantics {} else Modifier,
        )
    }
}

/**
 * FAB of the [MtNavigationRail] header: an icon and a short label under it («Новая операция» in two lines), 64 wide —
 * an extended FAB does not fit the rail.
 */
@Composable
fun MtRailFab(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String = "add") {
    val colors = MonetaTheme.colors
    Column(
        modifier
            .width(64.dp)
            .shadow(Elevation.level3, MtShapes.lg)
            .clip(MtShapes.lg)
            .background(colors.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Spacing.space3, horizontal = Spacing.space1),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        MtIcon(icon, tint = colors.onPrimary)
        Text(text, style = MonetaTheme.typography.labelSmall, color = colors.onPrimary, textAlign = TextAlign.Center)
    }
}

/**
 * The action of the rail header button. The shell gives it a default; a screen shown on a wide window may take it over
 * with [OverrideRailAction] while it is composed (the feed opens a new operation in its detail column).
 */
@Stable
class RailAction internal constructor() {
    private val overrides = mutableStateListOf<State<() -> Unit>>()

    /** The latest override, or `null` — then the default runs. */
    val override: (() -> Unit)? get() = overrides.lastOrNull()?.value

    internal fun add(action: State<() -> Unit>) = overrides.add(action)

    internal fun remove(action: State<() -> Unit>) = overrides.remove(action)
}

val LocalRailAction = staticCompositionLocalOf<RailAction?> { null }

@Composable
fun rememberRailAction(): RailAction = remember { RailAction() }

/** While composed and [enabled], the rail header button calls [onClick] instead of its default. */
@Composable
fun OverrideRailAction(enabled: Boolean = true, onClick: () -> Unit) {
    val rail = LocalRailAction.current ?: return
    val current = rememberUpdatedState(onClick)
    DisposableEffect(rail, enabled) {
        if (enabled) rail.add(current)
        onDispose { rail.remove(current) }
    }
}
