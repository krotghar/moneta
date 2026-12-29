package app.moneta.core.designsystem.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.model.recurring.OccurrenceKey
import kotlinx.datetime.LocalDate

/** The native sheet of a planned payment, opened by the feed and by the card of an account. The ids are text. */
class IosPlanned(
    val ruleId: String,
    val date: String,
    val title: String,
    val amount: String,
    val spokenAmount: String,
    val lines: List<IosPlannedLine>,
    /** `null` — a payment planned once: there is no rule to open. */
    val repeats: String?,
    /** The day has not come and there is no rule: «Изменить» instead of «Изменить и провести». */
    val movable: Boolean,
) {
    companion object {
        fun of(key: OccurrenceKey, sheet: PlannedSheetUi, today: LocalDate): IosPlanned {
            val amount = formatAmount(sheet.amount, sheet.amountKind.sign)
            return IosPlanned(
                ruleId = key.recurringOperationId.value.toString(),
                date = key.date.toString(),
                title = sheet.title.substringAfterLast(" / "),
                amount = amount,
                spokenAmount = spokenAmount(amount),
                lines = sheet.lines.mapIndexed { index, line -> IosPlannedLine(line.label, line.value, late = index == 0 && key.date < today) },
                repeats = sheet.ruleText?.let(::wholeOrdinals),
                movable = sheet.ruleText == null && key.date > today,
            )
        }
    }
}

class IosPlannedLine(val label: String, val value: String, val late: Boolean)

/** The sign an amount of this kind is written with. */
val AmountKind.sign: AmountSign
    get() = when (this) {
        AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
        AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
        AmountKind.Transfer -> AmountSign.None
        AmountKind.Balance -> AmountSign.Auto
    }
