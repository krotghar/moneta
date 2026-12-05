package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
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
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.category.CategoryId
import app.moneta.feature.budget.state.BudgetNames
import app.moneta.feature.budget.state.OperationNote

/** The big figure of a breakdown tab, coloured `budget-over` when negative. */
@Composable
internal fun BreakdownTotal(amount: Money, negativeIsOver: Boolean = true) {
    val color = if (negativeIsOver && amount.amountMinor < 0) {
        MonetaTheme.extendedColors.budgetOver
    } else {
        MonetaTheme.colors.onSurface
    }
    Text(
        withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
        style = MonetaTheme.amountTypography.large,
        color = color,
        softWrap = false,
        maxLines = 1,
        modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
    )
}

/** Group title of breakdown lines with the group's total («Доходы ноября +853 200 ֏»). */
@Composable
internal fun BreakdownGroup(title: String, amount: Money, color: Color = Color.Unspecified) {
    val style = MonetaTheme.typography.titleSmall
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = 46.dp, top = Spacing.space3, bottom = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        Text(title, style = style, color = MonetaTheme.colors.onSurface, modifier = Modifier.weight(1f))
        Text(
            withCurrencyGlyphs(formatAmount(amount, AmountSign.Explicit)),
            style = style.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            color = if (color != Color.Unspecified) color else MonetaTheme.colors.onSurface,
            softWrap = false,
            maxLines = 1,
        )
    }
}

/** Grey information plate under a breakdown. */
@Composable
internal fun InfoPlate(
    text: String,
    icon: String = "info",
    modifier: Modifier = Modifier,
    inset: Dp = Spacing.space4,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = MonetaTheme.colors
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
        Column(Modifier.weight(1f)) {
            Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                MtButton(actionLabel, onAction, variant = ButtonVariant.Text)
            }
        }
    }
}

/** Title of an operation line: payee, comment, transfer counterpart, category — the first known. */
internal fun operationTitle(
    line: BreakdownLine.OperationLine,
    names: BudgetNames,
    incoming: Boolean,
    refund: Boolean = false,
): String = titleOf(line.kind, line.categoryId, names.operations[line.operationId], names, incoming, refund)

/** [operationTitle] of anything that has a [kind], a category and a [note]: an operation or a recurring rule. */
internal fun titleOf(
    kind: OperationKind,
    categoryId: CategoryId?,
    note: OperationNote?,
    names: BudgetNames,
    incoming: Boolean,
    refund: Boolean = false,
): String {
    val category = categoryId?.let(names.categories::get)
    return when (kind) {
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

/** «Итого» of the expected incomes: [BreakdownSum]'s layout, but with a «+» and in `planned`. */
@Composable
internal fun ExpectedSum(label: String, amount: Money) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.width(24.dp))
            Text(label, style = MonetaTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            Text(
                withCurrencyGlyphs(formatAmount(amount, AmountSign.Plus)),
                style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
                color = MonetaTheme.extendedColors.planned,
                softWrap = false,
                maxLines = 1,
            )
            Spacer(Modifier.width(20.dp))
        }
    }
}

/** «Свободно станет −11 190 ֏ → 842 010 ֏»: a breakdown line whose right side is two amounts. */
@Composable
internal fun FreeAfterLine(from: Money, to: Money) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            MtIcon("account_balance_wallet", size = 20.dp, tint = colors.onSurfaceVariant)
        }
        // The caption stays on one line; the amounts take the rest and may wrap at the arrow.
        Text("Свободно станет", style = MonetaTheme.typography.bodyMedium, color = colors.onSurface, softWrap = false, maxLines = 1)
        Text(
            withCurrencyGlyphs("${formatAmount(from, AmountSign.Auto)} → ${formatAmount(to, AmountSign.Auto)}"),
            style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.End),
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(20.dp))
    }
}
