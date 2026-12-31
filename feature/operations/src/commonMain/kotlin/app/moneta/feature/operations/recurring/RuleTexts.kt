package app.moneta.feature.operations.recurring

import app.moneta.core.model.common.PeriodUnit
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RuleEnding

/** The words of the form of a rule, one for all platforms. */
internal const val NEW_RULE_TITLE = "Новая регулярная"
internal const val DELETE_RULE = "Удалить правило"
internal const val EVERY_LABEL = "Раз в"
internal const val EVERY_DAYS_LABEL = "Раз в, дней"
internal const val UNIT_LABEL = "Единица"
internal const val CALENDAR_MONTH_LABEL = "Календарный месяц"
internal const val MONTH_DAY_LABEL = "Число"
internal const val LAST_DAY_TITLE = "последний день"
internal const val START_LABEL = "Начало"
internal const val ENDING_LABEL = "Окончание"
internal const val END_DATE_LABEL = "Последний повтор"
internal const val COUNT_LABEL = "Сколько раз"

/** In the order of [PeriodUnit]. */
internal val unitTitles = listOf("День", "Неделя", "Месяц", "Год")

/** «дн.» of «Раз в 30 дн.»; a month without the calendar counts days. */
internal val RecurringFormState.shortUnit: String
    get() = if (byDays) {
        "дн."
    } else {
        when (interval) {
            PeriodUnit.DAY -> "дн."
            PeriodUnit.WEEK -> "нед."
            PeriodUnit.MONTH -> "мес."
            PeriodUnit.YEAR -> "г."
        }
    }

internal fun everyText(form: RecurringFormState): String = "$EVERY_LABEL ${form.shownStep} ${form.shortUnit}"

internal fun endingTitle(ending: RuleEnding): String = when (ending) {
    RuleEnding.Never -> "никогда"
    RuleEnding.Date -> "дата"
    RuleEnding.Count -> "N раз"
}
