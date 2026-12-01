package app.moneytracker.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.Money

/**
 * What the amount is. For every kind except [Balance] the money is a magnitude: the sign comes from the kind.
 */
enum class AmountKind {
    /** `−18 400 ֏`, neutral `amount-expense`. */
    Expense,

    /** `+850 000 ֏`, `amount-income`. */
    Income,

    /** `500,00 $` without a sign, `amount-transfer`. */
    Transfer,

    /** Not yet posted recurring expense: `↻ −8 000 ֏`, `planned`. */
    PlannedExpense,

    /** Not yet posted recurring income: `↻ +120 000 ֏`, `planned`. */
    PlannedIncome,

    /** Signed balance: no sign when positive (`on-surface`), `−` and `error` when negative. */
    Balance,
}

/** The only way to show money: tabular digits, minor units and currency sign in the same style as the digits. */
@Composable
fun Amount(
    money: Money,
    kind: AmountKind,
    modifier: Modifier = Modifier,
    style: TextStyle = MoneyTrackerTheme.amountTypography.medium,
    color: Color = Color.Unspecified,
) {
    val text = formatAmount(money, kind.sign(money))
    val resolved = if (color != Color.Unspecified) color else kind.color(money)
    if (kind == AmountKind.PlannedExpense || kind == AmountKind.PlannedIncome) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            MtIcon(MtIcons.PLANNED, size = 18.dp, tint = resolved)
            AmountText(text, style, resolved)
        }
    } else {
        AmountText(text, style, resolved, modifier)
    }
}

/** Grey second line: conversion to the main currency (`≈ 16 470 ֏`) or the credited side of a transfer (`→ 193 750 ֏`). */
@Composable
fun SecondaryAmount(
    money: Money,
    modifier: Modifier = Modifier,
    prefix: String = "≈",
) {
    AmountText(
        text = secondaryAmountText(money, prefix),
        style = MoneyTrackerTheme.amountTypography.small,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
        modifier = modifier,
    )
}

/** `≈ 16 470 ֏` — rounded to whole units; any other [prefix] (`→`, the exact credited sum) keeps the minor units. */
internal fun secondaryAmountText(money: Money, prefix: String): String =
    "$prefix ${formatAmount(money, AmountSign.Auto, wholeUnits = prefix == "≈")}"

@Composable
internal fun AmountText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = withCurrencyGlyphs(text),
        modifier = modifier,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
}

private fun AmountKind.sign(money: Money): AmountSign = when {
    this == AmountKind.Balance || money.amountMinor < 0 -> AmountSign.Auto
    this == AmountKind.Expense || this == AmountKind.PlannedExpense -> AmountSign.Minus
    this == AmountKind.Income || this == AmountKind.PlannedIncome -> AmountSign.Plus
    else -> AmountSign.None
}

@Composable
private fun AmountKind.color(money: Money): Color {
    val extended = MoneyTrackerTheme.extendedColors
    return when (this) {
        AmountKind.Expense -> extended.amountExpense
        AmountKind.Income -> extended.amountIncome
        AmountKind.Transfer -> extended.amountTransfer
        AmountKind.PlannedExpense, AmountKind.PlannedIncome -> extended.planned
        AmountKind.Balance -> if (money.amountMinor < 0) MoneyTrackerTheme.colors.error else MoneyTrackerTheme.colors.onSurface
    }
}
