package app.moneytracker.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.Money

/**
 * «Свободно для распределения» card in the budget header, always in the main currency. Above zero —
 * `primary-container` and the «Распределить» button; zero — `surface-container-low` without a button; below
 * zero — `error-container`, [negativeLabel], [negativeHint] (how much to take back from envelopes) and the button:
 * envelope amounts are corrected through it.
 * The figure is followed by `chevron_right` and is a link to its breakdown ([onAmountClick]).
 */
@Composable
fun ToAssign(
    amount: Money,
    caption: String,
    onAmountClick: () -> Unit,
    onAssign: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Свободно для распределения",
    assignLabel: String = "Распределить",
    negativeLabel: String = "Распределено больше, чем есть",
    negativeHint: String? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val (container, content) = when {
        amount.amountMinor > 0 -> colors.primaryContainer to colors.onPrimaryContainer
        amount.amountMinor == 0L -> colors.surfaceContainerLow to colors.onSurface
        else -> colors.errorContainer to colors.onErrorContainer
    }
    Column(
        modifier.fillMaxWidth().clip(MtShapes.lg).background(container).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            val labelStyle = MoneyTrackerTheme.typography.labelMedium
            Text(if (amount.amountMinor < 0) negativeLabel else label, style = labelStyle, color = content, modifier = Modifier.weight(1f))
            Text(caption, style = labelStyle, color = content)
        }
        AmountWithChevron(
            text = formatAmount(amount, AmountSign.Auto),
            style = MoneyTrackerTheme.amountTypography.large,
            color = content,
            onClick = onAmountClick,
        )
        if (amount.amountMinor < 0 && negativeHint != null) {
            Text(withCurrencyGlyphs(negativeHint), style = MoneyTrackerTheme.typography.bodySmall, color = content)
        }
        if (amount.amountMinor != 0L) {
            Row(Modifier.padding(top = Spacing.space2)) {
                MtButton(assignLabel, onAssign, icon = "input")
            }
        }
    }
}

/**
 * Figure followed by a `chevron_right` 20 `on-surface-variant` 2 dp away: the mark of a figure that opens its
 * breakdown. With [onClick] the whole figure with the arrow is the touch target.
 */
@Composable
fun AmountWithChevron(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .then(if (onClick != null) Modifier.clip(MtShapes.xs).clickable(role = Role.Button, onClick = onClick) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmountText(text, style, color)
        MtIcon("chevron_right", size = 20.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}

/** Kind of the one-line note under an envelope. */
enum class EnvelopeNoteKind {
    /** «↻ ожидается 8 000 ֏ сегодня» — recurring operations, for reference only. */
    Planned,

    /** «не хватит 650 ֏ на регулярные» — expected recurring operations exceed the available amount. */
    Warning,

    /** «перерасход». */
    Overspent,
}

data class EnvelopeNote(val kind: EnvelopeNoteKind, val text: String)

/**
 * Envelope of a category in the month. On the right — «Доступно» as large coloured text without a plate:
 * above zero `budget-ok`, zero `on-surface-variant`, below zero `budget-over` with `−`. Under the name —
 * [caption] («расход 98 600 из 110 000»), one line. [note] — one more line, [goal] — the slot for a goal (В2).
 * «Доступно» is followed by a `chevron_right`. Tapping the row opens the envelope breakdown, tapping the figure
 * «Доступно» ([onAvailableClick]) moves money.
 */
@Composable
fun EnvelopeRow(
    name: String,
    icon: String,
    color: CategoryColor,
    caption: String,
    available: Money,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onAvailableClick: (() -> Unit)? = null,
    note: EnvelopeNote? = null,
    goal: (@Composable () -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    val availableColor = when {
        available.amountMinor > 0 -> extended.budgetOk
        available.amountMinor == 0L -> colors.onSurfaceVariant
        else -> extended.budgetOver
    }
    val gap = 10.dp
    var availableWidth by remember { mutableIntStateOf(0) }
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            CategoryAvatar(icon, color, size = 32.dp, iconSize = 18.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    style = MoneyTrackerTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, lineHeight = 22.sp),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    withCurrencyGlyphs(caption),
                    style = MoneyTrackerTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.onSizeChanged { availableWidth = it.width },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AmountText(
                    text = formatAmount(available, AmountSign.Auto),
                    style = MoneyTrackerTheme.amountTypography.medium.copy(
                        fontSize = 18.sp,
                        fontWeight = if (available.amountMinor == 0L) FontWeight.Medium else FontWeight.SemiBold,
                    ),
                    color = availableColor,
                    modifier = if (onAvailableClick != null) {
                        Modifier.clip(MtShapes.xs).clickable(role = Role.Button, onClick = onAvailableClick)
                    } else {
                        Modifier
                    },
                )
                MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
            }
        }
        val indent = Modifier.padding(start = 32.dp + gap)
        if (note != null) {
            val noteEnd = with(LocalDensity.current) { availableWidth.toDp() } + gap
            val (noteIcon, noteColor) = when (note.kind) {
                EnvelopeNoteKind.Planned -> MtIcons.PLANNED to extended.planned
                EnvelopeNoteKind.Warning -> MtIcons.WARNING to extended.budgetWarn
                EnvelopeNoteKind.Overspent -> MtIcons.ERROR to extended.budgetOver
            }
            Row(indent.padding(end = noteEnd), horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                MtIcon(noteIcon, size = 14.dp, tint = noteColor)
                Text(
                    withCurrencyGlyphs(note.text),
                    style = MoneyTrackerTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = noteColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (goal != null) Box(indent) { goal() }
    }
}

/** Goal progress under an envelope (В2): thin `budget-ok` bar and a caption. [progress] is 0..1. */
@Composable
fun EnvelopeGoal(progress: Float, caption: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(4.dp).clip(MtShapes.full).background(MoneyTrackerTheme.colors.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(MoneyTrackerTheme.extendedColors.budgetOk))
        }
        Text(withCurrencyGlyphs(caption), style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}

/**
 * Group of envelopes — the parent category — with its «доступно» total on the right. [icon] — an optional
 * 18 dp icon `on-surface-variant` 2 dp after the name (`chevron_right`, `expand_more`).
 */
@Composable
fun EnvelopeGroupHeader(name: String, trailing: String, modifier: Modifier = Modifier, icon: String? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4, bottom = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        Row(
            Modifier.weight(1f).alignByBaseline(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                style = MoneyTrackerTheme.typography.titleSmall,
                color = MoneyTrackerTheme.colors.onSurface,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (icon != null) MtIcon(icon, size = 18.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
        }
        Text(
            withCurrencyGlyphs(trailing),
            style = MoneyTrackerTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MoneyTrackerTheme.colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/**
 * Bottom sheet «из чего сложилась цифра»: grip, then the content — [BreakdownHeader], [BreakdownLine]s,
 * [BreakdownSum]. The sum of the lines always equals the figure on top. Put it into a `ModalBottomSheet` or draw
 * it in place; the surface is `surface-container-low` with the `radius-xl` top corners.
 */
@Composable
fun BreakdownSheet(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.sheet)
            .background(MoneyTrackerTheme.colors.surfaceContainerLow)
            .padding(top = Spacing.space2, bottom = Spacing.space4),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = Spacing.space3)
                .size(width = 32.dp, height = 4.dp)
                .alpha(0.5f)
                .clip(MtShapes.full)
                .background(MoneyTrackerTheme.colors.outline),
        )
        content()
    }
}

/** What the figure is («Доступно в «Кафе» · ноябрь») and the figure itself; [color] — `budget-over` when negative. */
@Composable
fun BreakdownHeader(title: String, total: Money, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.space4)) {
        Text(withCurrencyGlyphs(title), style = MoneyTrackerTheme.typography.bodyMedium, color = MoneyTrackerTheme.colors.onSurfaceVariant)
        AmountText(
            text = formatAmount(total, AmountSign.Auto),
            style = MoneyTrackerTheme.amountTypography.large,
            color = if (color != Color.Unspecified) color else MoneyTrackerTheme.colors.onSurface,
            modifier = Modifier.padding(bottom = Spacing.space2),
        )
    }
}

/**
 * Source line of a figure: icon · title with a [caption] · signed amount. [onClick] makes the title a link to
 * its own breakdown: the line ends with a `chevron_right`. [planned] — the reference «Ожидается» block in `planned`, not in the total.
 */
@Composable
fun BreakdownLine(
    icon: String,
    title: String,
    amount: Money,
    modifier: Modifier = Modifier,
    caption: String? = null,
    onClick: (() -> Unit)? = null,
    planned: Boolean = false,
    amountColor: Color = Color.Unspecified,
) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            MtIcon(icon, size = 20.dp, tint = if (planned) MoneyTrackerTheme.extendedColors.planned else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                withCurrencyGlyphs(title),
                style = MoneyTrackerTheme.typography.bodyMedium,
                color = colors.onSurface,
            )
            if (caption != null) {
                Text(withCurrencyGlyphs(caption), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        AmountText(
            text = formatAmount(amount, AmountSign.Explicit),
            style = MoneyTrackerTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = when {
                amountColor != Color.Unspecified -> amountColor
                planned -> MoneyTrackerTheme.extendedColors.planned
                else -> colors.onSurface
            },
        )
        if (onClick != null) {
            MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
        } else {
            Spacer(Modifier.width(20.dp))
        }
    }
}

/** «Итого» under the lines, separated by an `outline-variant` rule. */
@Composable
fun BreakdownSum(label: String, amount: Money, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val colors = MoneyTrackerTheme.colors
    Column(modifier.fillMaxWidth().padding(top = 6.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.width(24.dp))
            Text(label, style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            AmountText(
                text = formatAmount(amount, AmountSign.Auto),
                style = MoneyTrackerTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
                color = if (color != Color.Unspecified) color else colors.onSurface,
            )
            Spacer(Modifier.width(20.dp))
        }
    }
}

/** Overspending plate in a breakdown: what happens at the end of the month. */
@Composable
fun BreakdownAlert(text: String, modifier: Modifier = Modifier, icon: String = MtIcons.ERROR) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space4)
            .clip(MtShapes.md)
            .background(colors.errorContainer)
            .padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.onErrorContainer)
        Text(withCurrencyGlyphs(text), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onErrorContainer)
    }
}
