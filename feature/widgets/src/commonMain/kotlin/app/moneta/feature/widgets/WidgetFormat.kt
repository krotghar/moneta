package app.moneta.feature.widgets

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlin.math.roundToInt

internal const val HIDDEN_AMOUNT_DOTS = "•••"

/** Amount for a widget: whole units, six-per-em space between thousands (Roboto has no thin space), or dots when [hidden]. */
fun widgetAmount(money: Money, hidden: Boolean, sign: AmountSign = AmountSign.Auto): String =
    if (hidden) {
        "$HIDDEN_AMOUNT_DOTS ${currencySymbol(money.currency)}"
    } else {
        formatAmount(money, sign, wholeUnits = true).replace(' ', ' ')
    }

/** «8 %», «<1 %» for a share above zero that rounds to nothing. */
fun widgetPercent(ratio: Double): String {
    val percent = (ratio * 100).roundToInt()
    return if (percent == 0 && ratio > 0) "<1 %" else "$percent %"
}

/** `ноябрь`. */
fun monthLower(month: YearMonth): String = RuDates.monthName(month, month.year).lowercase()
