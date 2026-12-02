package app.moneta.feature.imports.ui.model

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.RecurrenceText
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.feature.imports.ui.text.ImportTexts
import app.moneta.feature.imports.ui.text.pluralRu
import app.moneta.imports.zenmoney.model.RecurringCandidate
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

internal data class RuleRow(
    val zenId: String,
    val title: String,
    val subtitle: String,
    /** «уже перенесено» or `null`. */
    val note: String?,
    val amount: Money,
    val amountKind: AmountKind,
    val checked: Boolean,
)

internal const val ALREADY_IMPORTED_NOTE = "уже перенесено"

internal fun ruleRow(candidate: RecurringCandidate, checked: Boolean): RuleRow {
    val fromCategory = candidate.categoryName != null
    val title = candidate.categoryName ?: candidate.payeeName ?: kindTitle(candidate.kind)
    val payeeInSubtitle = if (fromCategory) candidate.payeeName else null
    val subtitle = listOfNotNull(
        schedule(candidate.unit, candidate.step, candidate.startDate, candidate.weekdays),
        candidate.accountName,
        payeeInSubtitle,
    ).joinToString(" · ")
    return RuleRow(
        zenId = candidate.zenId,
        title = title,
        subtitle = subtitle,
        note = if (candidate.alreadyImported) ALREADY_IMPORTED_NOTE else null,
        amount = candidate.amount,
        amountKind = when (candidate.kind) {
            OperationKind.EXPENSE -> AmountKind.Expense
            OperationKind.INCOME -> AmountKind.Income
            OperationKind.TRANSFER, OperationKind.DEBT -> AmountKind.Transfer
        },
        checked = checked,
    )
}

private fun kindTitle(kind: OperationKind): String = when (kind) {
    OperationKind.EXPENSE -> "Расход"
    OperationKind.INCOME -> "Доход"
    OperationKind.TRANSFER -> "Перевод"
    OperationKind.DEBT -> "Долг"
}

internal fun schedule(
    unit: PeriodUnit,
    step: Int,
    startDate: LocalDate,
    weekdays: Set<DayOfWeek> = emptySet(),
): String = if (unit == PeriodUnit.WEEK && weekdays.size > 1) {
    RecurrenceText.describe(RecurrenceRule(startDate, null, unit, step, weekdays))
} else when (unit) {
    PeriodUnit.DAY -> if (step == 1) "каждый день" else "раз в $step дн."
    PeriodUnit.WEEK -> if (step == 1) {
        "${weekdayEvery(startDate.dayOfWeek)} ${weekdayAccusative(startDate.dayOfWeek)}"
    } else {
        "раз в $step нед., по ${weekdayDative(startDate.dayOfWeek)}"
    }
    PeriodUnit.MONTH -> if (step == 1) "каждое ${startDate.day}-е" else "раз в $step мес., ${startDate.day}-го"
    PeriodUnit.YEAR -> {
        val date = "${startDate.day} ${monthGenitive(startDate.month)}"
        if (step == 1) "каждый год, $date" else "раз в $step г., $date"
    }
}

private fun weekdayEvery(day: DayOfWeek): String = when (day) {
    DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY -> "каждую"
    DayOfWeek.SUNDAY -> "каждое"
    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY -> "каждый"
}

private fun weekdayAccusative(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "понедельник"
    DayOfWeek.TUESDAY -> "вторник"
    DayOfWeek.WEDNESDAY -> "среду"
    DayOfWeek.THURSDAY -> "четверг"
    DayOfWeek.FRIDAY -> "пятницу"
    DayOfWeek.SATURDAY -> "субботу"
    DayOfWeek.SUNDAY -> "воскресенье"
}

private fun weekdayDative(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "понедельникам"
    DayOfWeek.TUESDAY -> "вторникам"
    DayOfWeek.WEDNESDAY -> "средам"
    DayOfWeek.THURSDAY -> "четвергам"
    DayOfWeek.FRIDAY -> "пятницам"
    DayOfWeek.SATURDAY -> "субботам"
    DayOfWeek.SUNDAY -> "воскресеньям"
}

private fun monthGenitive(month: Month): String = when (month) {
    Month.JANUARY -> "января"
    Month.FEBRUARY -> "февраля"
    Month.MARCH -> "марта"
    Month.APRIL -> "апреля"
    Month.MAY -> "мая"
    Month.JUNE -> "июня"
    Month.JULY -> "июля"
    Month.AUGUST -> "августа"
    Month.SEPTEMBER -> "сентября"
    Month.OCTOBER -> "октября"
    Month.NOVEMBER -> "ноября"
    Month.DECEMBER -> "декабря"
}

internal fun rulesHeader(total: Int): String =
    "Найдено $total ${pluralRu(total, "правило", "правила", "правил")}"

internal fun selectAllLabel(selected: Int, total: Int): String =
    if (total > 0 && selected == total) ImportTexts.CLEAR_ALL else ImportTexts.SELECT_ALL

internal fun selectedLabel(selected: Int, total: Int): String = "Выбрано $selected из $total"

internal fun confirmLabel(selected: Int): String =
    if (selected == 0) ImportTexts.CONTINUE_WITHOUT_RULES else "Перенести $selected"
