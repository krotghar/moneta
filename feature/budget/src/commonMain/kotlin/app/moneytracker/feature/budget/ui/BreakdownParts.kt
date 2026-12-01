package app.moneytracker.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneytracker.core.budget.BreakdownLine
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.feature.budget.state.BudgetNames

/** The big figure of a breakdown tab, coloured `budget-over` when negative. */
@Composable
internal fun BreakdownTotal(amount: Money, negativeIsOver: Boolean = true) {
    val color = if (negativeIsOver && amount.amountMinor < 0) {
        MoneyTrackerTheme.extendedColors.budgetOver
    } else {
        MoneyTrackerTheme.colors.onSurface
    }
    Text(
        withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
        style = MoneyTrackerTheme.amountTypography.large,
        color = color,
        softWrap = false,
        maxLines = 1,
        modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
    )
}

/** Group title of breakdown lines with the group's total («Доходы ноября +853 200 ֏»). */
@Composable
internal fun BreakdownGroup(title: String, amount: Money, color: Color = Color.Unspecified) {
    val style = MoneyTrackerTheme.typography.titleSmall
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = 46.dp, top = Spacing.space3, bottom = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        Text(title, style = style, color = MoneyTrackerTheme.colors.onSurface, modifier = Modifier.weight(1f))
        Text(
            withCurrencyGlyphs(formatAmount(amount, AmountSign.Explicit)),
            style = style.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            color = if (color != Color.Unspecified) color else MoneyTrackerTheme.colors.onSurface,
            softWrap = false,
            maxLines = 1,
        )
    }
}

/** Grey information plate under a breakdown. */
@Composable
internal fun InfoPlate(text: String, icon: String = "info", modifier: Modifier = Modifier, inset: Dp = Spacing.space4) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .clip(MtShapes.md)
            .background(colors.surfaceContainerHigh)
            .padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.onSurfaceVariant)
        Text(withCurrencyGlyphs(text), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** Title of an operation line: payee, comment, transfer counterpart, category — the first known. */
internal fun operationTitle(
    line: BreakdownLine.OperationLine,
    names: BudgetNames,
    incoming: Boolean,
    refund: Boolean = false,
): String {
    val note = names.operations[line.operationId]
    val category = line.categoryId?.let(names.categories::get)
    return when (line.kind) {
        OperationKind.TRANSFER -> {
            val other = if (incoming) note?.transferFrom else note?.transferTo
            val otherName = other?.let(names.accounts::get)
            when {
                otherName != null && incoming -> "Перевод с «$otherName»"
                otherName != null -> "Перевод на «$otherName»"
                else -> "Перевод"
            }
        }
        OperationKind.DEBT -> {
            val who = note?.payee
            when {
                who != null && incoming -> "Вернул долг: $who"
                who != null -> "Дал в долг: $who"
                incoming -> "Долг вернули"
                else -> "Дал в долг"
            }
        }
        OperationKind.INCOME -> if (refund) {
            note?.payee ?: note?.comment ?: category ?: "Возврат"
        } else {
            category ?: note?.payee ?: note?.comment ?: "Доход"
        }
        OperationKind.EXPENSE -> note?.payee ?: note?.comment ?: category ?: "Расход"
    }
}

/** «29 ноя · Карта» and, for another currency, its own amount: «· 24,80 $». */
internal fun operationCaption(line: BreakdownLine.OperationLine, names: BudgetNames): String {
    val parts = mutableListOf(RuDates.shortDate(line.date))
    names.accounts[line.accountId]?.let(parts::add)
    if (line.original.currency != line.amount.currency) {
        parts += formatAmount(Money(kotlin.math.abs(line.original.amountMinor), line.original.currency), AmountSign.None)
    }
    return parts.joinToString(" · ")
}
