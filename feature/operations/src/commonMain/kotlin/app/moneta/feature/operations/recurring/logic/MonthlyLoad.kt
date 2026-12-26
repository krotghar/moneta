package app.moneta.feature.operations.recurring.logic

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.isOneTime
import kotlin.math.roundToLong
import kotlinx.datetime.LocalDate

/**
 * What the expense rules in force cost in an average month, in the main currency and rounded to a thousand. [total] is
 * `null` when no expense rule could be counted; [skipped] — some were left out for the lack of a rate.
 */
internal data class MonthlyLoad(val total: Money?, val skipped: Boolean) {

    companion object {
        private const val DAYS_IN_MONTH = 365.25 / 12
        private const val WEEKS_IN_MONTH = 365.25 / 84
        private const val ROUNDING = 1_000

        /** [toMain] converts another currency by its latest rate; `null` — there is no rate. */
        fun of(
            rules: List<RecurringOperation>,
            handled: Set<OccurrenceKey>,
            refs: RecurringRefs,
            today: LocalDate,
            main: CurrencyCode,
            toMain: (Money) -> Money?,
        ): MonthlyLoad {
            var sum = 0.0
            var counted = false
            var skipped = false
            rules.forEach { rule ->
                val expense = rule.details as? OperationDetails.Expense ?: return@forEach
                if (rule.meta.deletedAt != null || rule.isOneTime || RecurringPlan.isFinished(rule, handled, today)) return@forEach
                val money = refs.money(expense.accountId, expense.amountMinor)
                val converted = if (money.currency == main) money else toMain(money)
                if (converted == null) {
                    skipped = true
                } else {
                    sum += converted.amountMinor * perMonth(rule.rule)
                    counted = true
                }
            }
            var unit = ROUNDING.toLong()
            repeat(CurrencyMinorUnits.of(main)) { unit *= 10 }
            return MonthlyLoad(if (counted) Money((sum / unit).roundToLong() * unit, main) else null, skipped)
        }

        private fun perMonth(rule: RecurrenceRule): Double = when (rule.unit) {
            PeriodUnit.DAY -> DAYS_IN_MONTH / rule.step
            PeriodUnit.WEEK -> WEEKS_IN_MONTH * rule.effectiveWeekdays.size / rule.step
            PeriodUnit.MONTH -> 1.0 / rule.step
            PeriodUnit.YEAR -> 1.0 / 12 / rule.step
        }
    }
}
