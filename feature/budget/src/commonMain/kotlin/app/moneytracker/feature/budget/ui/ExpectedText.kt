package app.moneytracker.feature.budget.ui

import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.model.money.Money
import app.moneytracker.feature.budget.state.ExpectedIncomeUi
import app.moneytracker.feature.budget.state.ExpectedRowUi
import app.moneytracker.feature.budget.state.ExpectedVerdict
import kotlinx.datetime.YearMonth

/** «зарплата 30 ноя» and, for several incomes, «зарплата 30 ноя и ещё 1». */
internal fun expectedLead(rows: List<ExpectedRowUi>): String {
    val first = rows.first()
    val title = if (first.titleIsPhrase) first.title.replaceFirstChar { it.lowercase() } else first.title
    val lead = title + " " + RuDates.shortDate(first.date)
    return if (rows.size > 1) "$lead и ещё ${rows.size - 1}" else lead
}

/** Second line of the row under «Свободные»: the lead and, for negative free money, whether the expected covers it. */
internal fun expectedSubline(expected: ExpectedIncomeUi): String {
    val lead = expectedLead(expected.rows)
    return when (val verdict = expected.verdict) {
        null -> lead
        ExpectedVerdict.Covers -> "$lead — перерасход покроется"
        is ExpectedVerdict.Short -> "$lead — не покроется, не хватит ${formatAmount(-verdict.left, AmountSign.None)}"
    }
}

internal fun expectedShortAlert(left: Money): String =
    "Ожидаемого не хватит на перерасход: останется ${formatAmount(left, AmountSign.Auto)}. Уменьшите суммы в конвертах."

internal fun expectedSheetTitle(month: YearMonth): String = "Ожидается до конца ${RuDates.genitive(month)}"
