package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.TagColor

/**
 * Filter chip of the feed and the budget. Selected — `secondary-container` with a check; [dropdown] — an
 * arrow after the label, the label holds the chosen value («Ноябрь», «Все счета»). [compact] — the 28 high
 * variant for the filter row above a list ([ChipRow]); it has no check icon.
 */
@Composable
fun MtFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dropdown: Boolean = false,
    compact: Boolean = false,
    leadingIcon: String? = null,
    /** The label gives way with an ellipsis. Only for a chip in a place of a known width: in a scrolled row it would vanish. */
    shrinks: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val content = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    val iconSize = if (compact) 16.dp else 18.dp
    ChipSurface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        height = if (compact) 28.dp else 32.dp,
        start = if (compact) Spacing.space2 else Spacing.space3,
        end = if (compact) Spacing.space1 else Spacing.space3,
        gap = if (compact) 0.dp else 6.dp,
        dropdown = dropdown,
    ) {
        val leading = leadingIcon ?: if (selected && !compact && !dropdown) "check" else null
        if (leading != null) MtIcon(leading, size = iconSize, tint = content)
        Text(
            label,
            style = if (compact) MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp) else MonetaTheme.typography.labelLarge,
            color = content,
            modifier = if (shrinks) Modifier.weight(1f, fill = false) else Modifier,
            maxLines = 1,
            softWrap = !shrinks,
            overflow = if (shrinks) TextOverflow.Ellipsis else TextOverflow.Clip,
        )
        if (dropdown) MtIcon("arrow_drop_down", size = iconSize, tint = content)
    }
}

/** Category chip for filters and a chosen value in forms. A subcategory is written «Продукты / Рынок». */
@Composable
fun MtCategoryChip(
    label: String,
    icon: String,
    color: CategoryColor,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    ChipSurface(selected, onClick, modifier, height = 32.dp, start = Spacing.space1, end = Spacing.space3, gap = 6.dp) {
        CategoryAvatar(icon, color, size = 24.dp, iconSize = 16.dp)
        Text(
            label,
            style = MonetaTheme.typography.labelLarge,
            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            maxLines = 1,
        )
    }
}

/** Tag: text and outline in the tag colour, never a fill — fills belong to categories. Shown with `#`. */
@Composable
fun MtTagChip(
    name: String,
    color: TagColor,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val tint = MonetaTheme.extendedColors.tag(color)
    Row(
        modifier
            .height(24.dp)
            .clip(MtShapes.xs)
            .border(1.dp, tint, MtShapes.xs)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("#", style = MonetaTheme.typography.labelMedium, color = tint.copy(alpha = 0.7f))
        Text(name, style = MonetaTheme.typography.labelMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Dashed «+ метка» at the end of the tag row. */
@Composable
fun MtAddChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .height(24.dp)
            .clip(MtShapes.xs)
            .dashedBorder(1.dp, colors.outlineVariant, MtShapes.xs)
            .clickable(onClick = onClick)
            .padding(start = Spacing.space1, end = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("add", size = 16.dp, tint = colors.onSurfaceVariant)
        Text(label, style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

/** Badge «↻ по плану · 5 дек» on everything that came from a recurring operation and is not posted yet. */
@Composable
fun PlannedBadge(text: String, modifier: Modifier = Modifier, late: Boolean = false) {
    val extended = MonetaTheme.extendedColors
    val container = if (late) MonetaTheme.colors.errorContainer else extended.plannedContainer
    val content = if (late) MonetaTheme.colors.onErrorContainer else extended.onPlannedContainer
    Row(
        modifier
            .height(20.dp)
            .clip(MtShapes.xs)
            .background(container)
            .padding(start = Spacing.space1, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(MtIcons.PLANNED, size = 14.dp, tint = content)
        Text(
            text,
            style = MonetaTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp),
            color = content,
            maxLines = 1,
        )
    }
}

/** Grey label «вне бюджета» in the subtitle of an account that is not counted in the budget. */
@Composable
fun BudgetLabel(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(20.dp)
            .clip(MtShapes.xs)
            .background(MonetaTheme.colors.surfaceContainerHigh)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MonetaTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = MonetaTheme.colors.onSurfaceVariant, maxLines = 1)
    }
}

/** Row of chips with a 4 gap that wraps instead of clipping when there is no room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) { content() }
}

/** Round category avatar: the `cat-N` sign in a pale circle of the same colour. */
@Composable
fun CategoryAvatar(
    icon: String,
    color: CategoryColor,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 24.dp,
) {
    Box(
        modifier.size(size).clip(MtShapes.full).background(MonetaTheme.extendedColors.categoryCircle(color)),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, size = iconSize, tint = MonetaTheme.extendedColors.category(color))
    }
}

@Composable
private fun ChipSurface(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    height: Dp,
    start: Dp,
    end: Dp,
    gap: Dp,
    dropdown: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .height(height)
            .clip(MtShapes.sm)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .border(1.dp, if (selected) colors.secondaryContainer else colors.outlineVariant, MtShapes.sm)
            .then(
                if (dropdown) {
                    Modifier.clickable(role = Role.DropdownList, onClick = onClick)
                } else {
                    Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
                },
            )
            .padding(start = start, end = end),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
