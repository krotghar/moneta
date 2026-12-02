package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.ExpectedIncomeUi
import app.moneta.feature.budget.state.ExpectedRowUi
import app.moneta.feature.budget.state.ExpectedVerdict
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

/** «≈ 2 750 ֏»: the sum in the header of «Ожидается в <месяце>», rounded to whole units like the `≈` of its rows. */
internal fun expectedBlockTotal(total: Money): String = "≈ " + formatAmount(total, AmountSign.None, wholeUnits = true)

internal fun expectedShortAlert(left: Money): String =
    "Ожидаемого не хватит на перерасход: останется ${formatAmount(left, AmountSign.Auto)}. Уменьшите суммы в конвертах."

internal fun expectedSheetTitle(month: YearMonth): String = "Ожидается до конца ${RuDates.genitive(month)}"

/** Badge of an occurrence of a rule that is dated before today and still not posted. */
internal const val OVERDUE_BADGE = "просрочена"

/** An overdue row has no date in its badge, so the subline starts with it: «28 ноя · Карта Ameria». */
internal fun expectedRowSubtitle(row: ExpectedRowUi): String =
    if (row.overdue) listOf(RuDates.shortDate(row.date), row.subtitle).filter { it.isNotEmpty() }.joinToString(" · ") else row.subtitle
