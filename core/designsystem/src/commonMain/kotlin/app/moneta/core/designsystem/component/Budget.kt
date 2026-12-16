package app.moneta.core.designsystem.component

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money

/**
 * «Свободно для распределения» card in the budget header, always in the main currency. Above zero —
 * `budget-ok-container` and the «Распределить» button; zero — `surface-container-low` without a button; below
 * zero — `error-container`, [negativeLabel], [negativeHint] (how much to take back from envelopes) and the outlined
 * [negativeAssignLabel] button: envelope amounts are lowered through it.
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
    negativeAssignLabel: String = "Уменьшить суммы",
) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val (container, content) = when {
        amount.amountMinor > 0 -> extended.budgetOkContainer to extended.onBudgetOkContainer
        amount.amountMinor == 0L -> colors.surfaceContainerLow to colors.onSurface
        else -> colors.errorContainer to colors.onErrorContainer
    }
    Column(
        modifier.fillMaxWidth().clip(MtShapes.lg).background(container).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            val labelStyle = MonetaTheme.typography.labelMedium
            Text(if (amount.amountMinor < 0) negativeLabel else label, style = labelStyle, color = content, modifier = Modifier.weight(1f))
            Text(caption, style = labelStyle, color = content)
        }
        AmountWithChevron(
            text = formatAmount(amount, AmountSign.Auto),
            style = MonetaTheme.amountTypography.large,
            color = content,
            onClick = onAmountClick,
        )
        if (amount.amountMinor < 0 && negativeHint != null) {
            Text(withCurrencyGlyphs(negativeHint), style = MonetaTheme.typography.bodySmall, color = content)
        }
        if (amount.amountMinor > 0) {
            Row(Modifier.padding(top = Spacing.space2)) {
                MtButton(assignLabel, onAssign, icon = "input")
            }
        } else if (amount.amountMinor < 0) {
            Row(Modifier.padding(top = Spacing.space2)) {
                MtButton(negativeAssignLabel, onAssign, variant = ButtonVariant.Outlined, icon = "remove")
            }
        }
    }
}

/** Tone of a [BudgetAlertRow]: [Over] — envelopes below zero (`error-container`), [Todo] — something to sort out. */
enum class BudgetAlertTone { Over, Todo }

/**
 * A plate that leads to something to fix: «Перерасход · 2 конверта · 3 120 ֏» under «Свободно», «1 операция без
 * категории» on the budget and in the feed. [Over] is `error-container`; [Todo] is `surface-container-low` with the
 * icon in `budget-warn`. The whole plate is one button with `chevron_right`.
 */
@Composable
fun BudgetAlertRow(
    title: String,
    tone: BudgetAlertTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: String = if (tone == BudgetAlertTone.Over) MtIcons.WARNING else "help",
) {
    val colors = MonetaTheme.colors
    val (container, content, iconTint) = when (tone) {
        BudgetAlertTone.Over -> Triple(colors.errorContainer, colors.onErrorContainer, colors.error)
        BudgetAlertTone.Todo -> Triple(colors.surfaceContainerLow, colors.onSurface, MonetaTheme.extendedColors.budgetWarn)
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MtShapes.md)
            .background(container)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space3, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 20.dp, tint = iconTint)
        Column(Modifier.weight(1f)) {
            Text(
                withCurrencyGlyphs(title),
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                color = content,
            )
            if (subtitle != null) {
                Text(withCurrencyGlyphs(subtitle), style = MonetaTheme.typography.bodySmall, color = content)
            }
        }
        MtIcon("chevron_right", size = 20.dp, tint = content)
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
        MtIcon("chevron_right", size = 20.dp, tint = MonetaTheme.colors.onSurfaceVariant)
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

    /** «перерасход N ֏ покрыт родителем» — the overspending is covered by the parent's own money. */
    Covered,
}

/** Position of a subcategory row in the tree of its group: the vertical line goes down the whole row or to its middle. */
enum class TreeLine { Middle, Last }

data class EnvelopeNote(val kind: EnvelopeNoteKind, val text: String)

/**
 * Envelope of a category in the month. On the right — «Доступно» as large coloured text without a plate:
 * above zero `budget-ok`, zero `on-surface-variant`, below zero `budget-over` with `−`. Under the name —
 * [caption] («расход 98 600 из 110 000»), one line. [note] — one more line, [goal] — the slot for a goal (В2).
 * «Доступно» is followed by a `chevron_right` unless [chevron] is off (the row tap edits the amount, not a
 * breakdown). [nameTrailing] — a slot after the name (the expand button of a group row); [treeChild] — the row of a
 * subcategory: shifted to the right with the group's tree line (1 dp `outline-variant` at 31 dp).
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
    note: EnvelopeNote? = null,
    goal: (@Composable () -> Unit)? = null,
    chevron: Boolean = true,
    nameTrailing: (@Composable () -> Unit)? = null,
    treeChild: TreeLine? = null,
) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val lineColor = colors.outlineVariant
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
            .then(
                if (treeChild == null) {
                    Modifier
                } else {
                    Modifier.drawBehind {
                        val x = 31.dp.toPx()
                        val bottom = if (treeChild == TreeLine.Last) size.height / 2 else size.height
                        drawLine(lineColor, Offset(x, 0f), Offset(x, bottom), strokeWidth = 1.dp.toPx())
                    }
                },
            )
            .padding(
                start = if (treeChild == null) Spacing.space4 else 58.dp,
                end = Spacing.space4,
                top = Spacing.space2,
                bottom = Spacing.space2,
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            CategoryAvatar(icon, color, size = 32.dp, iconSize = 18.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MonetaTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, lineHeight = 22.sp),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    nameTrailing?.invoke()
                }
                if (caption.isNotEmpty()) {
                    Text(
                        withCurrencyGlyphs(caption),
                        style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                Modifier.onSizeChanged { availableWidth = it.width },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AmountText(
                    text = formatAmount(available, AmountSign.Auto),
                    style = MonetaTheme.amountTypography.medium.copy(
                        fontSize = 18.sp,
                        fontWeight = if (available.amountMinor == 0L) FontWeight.Medium else FontWeight.SemiBold,
                    ),
                    color = availableColor,
                )
                if (chevron) MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
            }
        }
        val indent = Modifier.padding(start = 32.dp + gap)
        if (note != null) {
            val noteEnd = with(LocalDensity.current) { availableWidth.toDp() } + gap
            val (noteIcon, noteColor) = when (note.kind) {
                EnvelopeNoteKind.Planned -> MtIcons.PLANNED to extended.planned
                EnvelopeNoteKind.Warning -> MtIcons.WARNING to extended.budgetWarn
                EnvelopeNoteKind.Overspent -> MtIcons.ERROR to extended.budgetOver
                EnvelopeNoteKind.Covered -> "check_circle" to extended.budgetOk
            }
            Row(indent.padding(end = noteEnd), horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                MtIcon(noteIcon, size = 14.dp, tint = noteColor)
                Text(
                    withCurrencyGlyphs(note.text),
                    style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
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
        Box(Modifier.weight(1f).height(4.dp).clip(MtShapes.full).background(MonetaTheme.colors.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(MonetaTheme.extendedColors.budgetOk))
        }
        Text(withCurrencyGlyphs(caption), style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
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
                style = MonetaTheme.typography.titleSmall,
                color = MonetaTheme.colors.onSurface,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (icon != null) MtIcon(icon, size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        }
        Text(
            withCurrencyGlyphs(trailing),
            style = MonetaTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MonetaTheme.colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/**
 * Bottom sheet «из чего сложилась цифра»: grip, then the content — [BreakdownHeader], [BreakdownLine]s,
 * [BreakdownSum]. The sum of the lines always equals the figure on top. Put it into a `ModalBottomSheet` or draw
 * it in place; the surface is `surface-container-low` with the `radius-xl` top corners. On a wide window (a dialog
 * or a panel of [MtAdaptiveSheet], a column of [MtListDetail]) there is no grip, only the 16 dp top padding.
 */
@Composable
fun BreakdownSheet(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val wide = isWideLayout()
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.sheet)
            .background(MonetaTheme.colors.surfaceContainerLow)
            .padding(top = if (wide) Spacing.space4 else Spacing.space2, bottom = Spacing.space4),
    ) {
        if (!wide) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = Spacing.space3)
                    .size(width = 32.dp, height = 4.dp)
                    .alpha(0.5f)
                    .clip(MtShapes.full)
                    .background(MonetaTheme.colors.outline),
            )
        }
        content()
    }
}

/** What the figure is («Доступно в «Кафе» · ноябрь») and the figure itself; [color] — `budget-over` when negative. */
@Composable
fun BreakdownHeader(title: String, total: Money, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.space4)) {
        Text(withCurrencyGlyphs(title), style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant)
        AmountText(
            text = formatAmount(total, AmountSign.Auto),
            style = MonetaTheme.amountTypography.large,
            color = if (color != Color.Unspecified) color else MonetaTheme.colors.onSurface,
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
    val colors = MonetaTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            MtIcon(icon, size = 20.dp, tint = if (planned) MonetaTheme.extendedColors.planned else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                withCurrencyGlyphs(title),
                style = MonetaTheme.typography.bodyMedium,
                color = colors.onSurface,
            )
            if (caption != null) {
                Text(withCurrencyGlyphs(caption), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        AmountText(
            text = formatAmount(amount, AmountSign.Explicit),
            style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = when {
                amountColor != Color.Unspecified -> amountColor
                planned -> MonetaTheme.extendedColors.planned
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
    val colors = MonetaTheme.colors
    Column(modifier.fillMaxWidth().padding(top = 6.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.width(24.dp))
            Text(label, style = MonetaTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            AmountText(
                text = formatAmount(amount, AmountSign.Auto),
                style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
                color = if (color != Color.Unspecified) color else colors.onSurface,
            )
            Spacer(Modifier.width(20.dp))
        }
    }
}

/** Overspending plate in a breakdown: what happens at the end of the month. */
@Composable
fun BreakdownAlert(text: String, modifier: Modifier = Modifier, icon: String = MtIcons.ERROR) {
    val colors = MonetaTheme.colors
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
        Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = colors.onErrorContainer)
    }
}
