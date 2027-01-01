package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.content.AlertContent
import app.moneta.core.designsystem.content.freeColors
import app.moneta.core.designsystem.content.FreeContent
import app.moneta.core.designsystem.content.EnvelopeRowUi
import app.moneta.core.designsystem.content.EnvelopeRowContent
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money

/**
 * The card of the free money over the budget: above zero «Распределить», below zero «Уменьшить суммы» — amounts are
 * lowered through it, zero has no button. The figure opens its breakdown.
 */
@Composable
fun ToAssign(amount: Money, onAmountClick: () -> Unit, onAssign: () -> Unit, modifier: Modifier = Modifier) {
    val (container, content) = freeColors(amount)
    Box(modifier.fillMaxWidth().clip(MtShapes.lg).background(container).padding(Spacing.space4)) {
        FreeContent(
            amount = amount,
            stacked = LocalDensity.current.fontScale >= 1.5f,
            onAmount = onAmountClick,
            action = when {
                amount.amountMinor > 0 -> ({ MtButton("Распределить", onAssign, icon = "input") })
                amount.amountMinor < 0 -> ({
                    MtButton(
                        "Уменьшить суммы", onAssign, variant = ButtonVariant.Outlined, icon = "remove",
                        contentColor = content, borderColor = content,
                    )
                })
                else -> null
            },
        )
    }
}

/** Tone of a [BudgetAlertRow]: [Over] — envelopes below zero (`error-container`), [Todo] — something to sort out. */
enum class BudgetAlertTone { Over, Todo }

/**
 * A plate that leads to something to fix: «Перерасход · 3 120 ֏» under «Свободно», «1 операция без категории» on the
 * budget and in the feed. [Over] is `error-container`; [Todo] is `surface-container-low` with the icon in
 * `budget-warn`. The whole plate is one button with `chevron_right`; [action] is a button of its own instead of the
 * arrow. Without [onClick] the plate only tells.
 */
@Composable
fun BudgetAlertRow(
    title: String,
    tone: BudgetAlertTone,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: String = if (tone == BudgetAlertTone.Over) MtIcons.WARNING else "help",
    singleLine: Boolean = false,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val colors = MonetaTheme.colors
    val (container, content, iconTint) = when (tone) {
        BudgetAlertTone.Over -> Triple(colors.errorContainer, colors.onErrorContainer, colors.error)
        BudgetAlertTone.Todo -> Triple(colors.surfaceContainerLow, colors.onSurface, MonetaTheme.extendedColors.budgetWarn)
    }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MtShapes.md)
            .background(container)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = Spacing.space3, end = if (action != null) Spacing.space2 else Spacing.space3)
            .padding(vertical = Spacing.space2),
        contentAlignment = Alignment.CenterStart,
    ) {
        val stacked = LocalDensity.current.fontScale >= 1.5f
        val trailing: (@Composable () -> Unit)? = when {
            // Under the text the word of the button starts where the text does.
            action != null -> ({
                MtButton(
                    action, onAction, if (stacked) Modifier.offset(x = -Spacing.space3) else Modifier,
                    variant = ButtonVariant.Text, contentColor = content,
                )
            })
            onClick == null -> ({})
            else -> null
        }
        AlertContent(title, icon, iconTint, stacked = stacked, singleLine = singleLine, subtitle = subtitle, color = content, trailing = trailing)
    }
}

/** Position of a subcategory row in the tree of its group: the vertical line goes down the whole row or to its middle. */
enum class TreeLine { Middle, Last }

/**
 * A row of the budget: [EnvelopeRowContent] with the touch and the margins. [tree] — the row of a subcategory: shifted
 * to the right with the group's tree line (1 dp `outline-variant` at 31 dp).
 */
@Composable
fun EnvelopeRow(
    row: EnvelopeRowUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chevron: Boolean = true,
    tree: TreeLine? = null,
    expanded: Boolean? = null,
    onToggle: () -> Unit = {},
) {
    val lineColor = MonetaTheme.colors.outlineVariant
    EnvelopeRowContent(
        row = row,
        stacked = LocalDensity.current.fontScale >= 1.5f,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .then(
                if (tree == null) {
                    Modifier
                } else {
                    Modifier.drawBehind {
                        val x = 31.dp.toPx()
                        val bottom = if (tree == TreeLine.Last) size.height / 2 else size.height
                        drawLine(lineColor, Offset(x, 0f), Offset(x, bottom), strokeWidth = 1.dp.toPx())
                    }
                },
            )
            .heightIn(min = 56.dp)
            .padding(
                start = if (tree == null) Spacing.space4 else 58.dp,
                end = Spacing.space4,
                top = Spacing.space2,
                bottom = Spacing.space2,
            ),
        expanded = expanded,
        onToggle = onToggle,
        chevron = chevron,
    )
}

/**
 * Bottom sheet of a card or a breakdown: grip, then the content. Put it into a `ModalBottomSheet` or draw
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
