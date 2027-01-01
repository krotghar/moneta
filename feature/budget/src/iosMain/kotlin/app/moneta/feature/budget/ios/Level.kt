package app.moneta.feature.budget.ios

import app.moneta.core.model.money.Money

/** What is left, of what there was before the spending [activity] of the month. */
fun levelOf(left: Money, activity: Money): Float {
    val had = (left - activity).amountMinor
    return if (had <= 0) 0f else (left.amountMinor.toFloat() / had).coerceIn(0f, 1f)
}
