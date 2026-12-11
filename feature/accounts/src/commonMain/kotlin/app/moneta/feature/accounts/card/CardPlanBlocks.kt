package app.moneta.feature.accounts.card

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

internal const val REFERENCE_LABEL = "справочно"
internal const val DEPOSIT_NOTE = "Баланс не меняется сам: начисление по выписке банка вводите доходом на этот вклад."
internal const val LOAN_NOTE =
    "График только показывает расчёт. Остаток меняют проведённые платежи — перевод с бюджетного счёта на кредит, расход из конверта «Кредит»."
internal const val NO_RULE_BANNER = "Платёж не заведён регулярной — в ленте его не будет."
internal const val FULL_SCHEDULE_LINK = "Весь график с процентами и телом"

@Composable
internal fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Box(modifier.fillMaxWidth().height(4.dp).clip(MtShapes.full).background(colors.surfaceContainerHighest)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(MtShapes.full).background(colors.primary))
    }
}

@Composable
internal fun GoalBlock(goal: GoalUi, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .border(1.dp, colors.outlineVariant, MtShapes.lg)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
            MtIcon("flag", size = 18.dp, tint = colors.primary)
            Text(
                withCurrencyGlyphs(goal.title),
                style = MonetaTheme.typography.titleSmall,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text("${goal.percent}\u00A0%", style = MonetaTheme.typography.labelLarge, color = colors.onSurface)
        }
        ProgressBar(goal.fraction)
        Text(withCurrencyGlyphs(goal.hint), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun SectionHeader(title: String, icon: String? = null, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        if (icon != null) MtIcon(icon, size = 18.dp, tint = colors.onSurface)
        Text(title, style = MonetaTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
        Text(REFERENCE_LABEL, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun LinkRow(text: String, trailingIcon: String, leadingIcon: String? = null, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) MtIcon(leadingIcon, size = 18.dp, tint = colors.primary)
        Text(text, style = MonetaTheme.typography.labelLarge, color = colors.primary, modifier = Modifier.weight(1f))
        MtIcon(trailingIcon, size = 18.dp, tint = colors.primary)
    }
}

/**
 * Interest of a deposit: collapsed — one line with the next accrual, so the history stays on the first screen; the
 * line opens the table (all accruals up to the end when the term is known).
 */
@Composable
internal fun DepositBlock(plan: CardPlan.Deposit, onToggle: () -> Unit) {
    val colors = MonetaTheme.colors
    val first = plan.accruals.firstOrNull() ?: return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        if (!plan.expanded) {
            SummaryRow(
                icon = "percent",
                text = "Проценты ${first.date} ${first.interest}",
                trailingIcon = "expand_more",
                onClickLabel = "Показать расчёт процентов",
                onClick = onToggle,
            )
            Text(DEPOSIT_NOTE, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            return@Column
        }
        SectionHeader("Проценты по расчёту", icon = "percent")
        Row(Modifier.fillMaxWidth()) {
            listOf("дата", "проценты", "станет").forEachIndexed { index, label ->
                Text(
                    label,
                    style = MonetaTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = if (index == 0) TextAlign.Start else TextAlign.End,
                )
            }
        }
        plan.accruals.forEachIndexed { index, row ->
            val color = if (index == 0) colors.onSurface else colors.onSurfaceVariant
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(row.date, style = MonetaTheme.typography.bodyMedium, color = color, modifier = Modifier.weight(1f))
                Text(
                    withCurrencyGlyphs(row.interest),
                    style = MonetaTheme.amountTypography.small,
                    color = color,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    withCurrencyGlyphs(row.balanceAfter),
                    style = MonetaTheme.amountTypography.small,
                    color = color,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Text(DEPOSIT_NOTE, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        LinkRow(text = "Свернуть", trailingIcon = "expand_less", onClick = onToggle)
    }
}

/**
 * A loan: the payment rule (or the offer to create one) and one line with the next payment that opens the full
 * schedule; the schedule table itself lives on its own screen.
 */
@Composable
internal fun LoanBlocks(plan: CardPlan.Loan, onCreateRule: () -> Unit, onOpenRules: () -> Unit, onOpenSchedule: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        val rule = plan.rule
        if (rule == null) {
            if (plan.next != null) Row(
                Modifier
                    .fillMaxWidth()
                    .dashedBorder(1.5.dp, MonetaTheme.extendedColors.planned, MtShapes.md)
                    .padding(start = Spacing.space3, end = Spacing.space2, top = Spacing.space2, bottom = Spacing.space2),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon("event_repeat", size = 18.dp, tint = MonetaTheme.extendedColors.planned)
                Text(NO_RULE_BANNER, style = MonetaTheme.typography.bodySmall, color = colors.onSurface, modifier = Modifier.weight(1f))
                MtButton("Создать", onCreateRule, variant = ButtonVariant.Planned)
            }
        } else {
            LinkRow(text = rule.text, trailingIcon = "chevron_right", leadingIcon = "event_repeat", onClick = onOpenRules)
        }
        val next = plan.next
        when {
            next != null -> SummaryRow(
                icon = "calendar_month",
                text = "Следующий платёж ${next.date} · ${next.payment}",
                trailingIcon = "chevron_right",
                onClickLabel = "Открыть график",
                onClick = if (plan.schedule) onOpenSchedule else null,
            )
            plan.schedule -> LinkRow(FULL_SCHEDULE_LINK, "chevron_right", leadingIcon = "calendar_month", onClick = onOpenSchedule)
            else -> plan.note?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        if (plan.schedule) Text(LOAN_NOTE, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** One line of a collapsed block: icon, text with tabular digits, and an arrow when it opens something. */
@Composable
private fun SummaryRow(icon: String, text: String, trailingIcon: String, onClickLabel: String, onClick: (() -> Unit)?) {
    val colors = MonetaTheme.colors
    val clickable = if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick) else Modifier
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MtShapes.sm).then(clickable),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(text),
            style = MonetaTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) MtIcon(trailingIcon, size = 20.dp, tint = colors.onSurfaceVariant)
    }
}
