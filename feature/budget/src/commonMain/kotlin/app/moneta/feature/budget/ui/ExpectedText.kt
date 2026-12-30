package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.ExpectedIncomeUi
import app.moneta.feature.budget.state.ExpectedRowUi
import kotlinx.datetime.YearMonth

/** «зарплата 30 ноя» and, for several incomes, «зарплата 30 ноя и ещё 1». */
internal fun expectedLead(rows: List<ExpectedRowUi>): String {
    val first = rows.first()
    val title = if (first.titleIsPhrase) first.title.replaceFirstChar { it.lowercase() } else first.title
    val lead = title + " " + RuDates.dayMonthShort(first.date)
    return if (rows.size > 1) "$lead и ещё ${rows.size - 1}" else lead
}

/** Second line of the row under «Свободные»: what and when, never whether it covers anything (8.6). */
internal fun expectedSubline(expected: ExpectedIncomeUi): String = expectedLead(expected.rows)

/** «≈ 2 750 ֏»: the sum in the header of «Ожидается в <месяце>», rounded to whole units like the `≈` of its rows. */
internal fun expectedBlockTotal(total: Money): String = "≈ " + formatAmount(total, AmountSign.None, wholeUnits = true)

internal fun expectedSheetTitle(month: YearMonth): String = "Ожидается до конца ${RuDates.genitive(month)}"

/** Badge of an occurrence of a rule that is dated before today and still not posted. */
internal const val OVERDUE_BADGE = "просрочена"

/** An overdue row has no date in its badge, so the subline starts with it: «28 ноя · Карта Ameria». */
internal fun expectedRowSubtitle(row: ExpectedRowUi): String =
    if (row.overdue) listOf(RuDates.dayMonthShort(row.date), row.subtitle).filter { it.isNotEmpty() }.joinToString(" · ") else row.subtitle
