package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.RecurrenceText
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.format.ungroupAmount
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.FieldKeyboard
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.MenuRow
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.StepperRow
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

private val kinds = listOf("Расход", "Доход", "Перевод")
private val units = listOf("День", "Неделя", "Месяц", "Год")
private const val MAX_PICKED_DAY = 30

/** A rule: what is paid, how often and until when; the nearest days follow every change. */
@Composable
internal fun RuleForm(link: ScrollLink, state: RecurringFormUiState.Ready, model: RecurringFormViewModel, takesFocus: Boolean, onStep: (RuleStep) -> Unit) {
    val form = state.form
    FormColumn(link) {
        Column {
            if (form.kind != RuleKind.Debt) {
                NativeSegments(kinds, form.kind.ordinal, { model.setKind(RuleKind.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
                Spacer(Modifier.height(16.dp))
            }
            Rows(payment(state, model, takesFocus, onStep))
            GroupHeader("Повтор", null)
            NativeSegments(units, form.interval.ordinal, { model.setInterval(PeriodUnit.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
            Spacer(Modifier.height(12.dp))
            if (form.interval == PeriodUnit.WEEK) Weekdays(form.weekdays, model::toggleWeekday)
            Rows(schedule(state, model, onStep))
            GroupHeader("Ближайшие", null)
            GroupCell(RowPlace.Single) {
                IosText(form.nextDates(state.datesFrom), IosTheme.type.body, IosTheme.colors.label, Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
            }
            if (state.isEdit) DeleteRow { onStep(RuleStep.Delete) }
        }
    }
}

@Composable
private fun Rows(rows: List<@Composable () -> Unit>) = rows.forEachIndexed { index, row -> GroupCell(RowPlace.of(index, rows.size)) { row() } }

private fun payment(
    state: RecurringFormUiState.Ready,
    model: RecurringFormViewModel,
    takesFocus: Boolean,
    onStep: (RuleStep) -> Unit,
): List<@Composable () -> Unit> = buildList {
    val form = state.form
    val accounts = state.data.accounts
    val from = accounts.firstOrNull { it.id == form.accountId }
    val to = accounts.firstOrNull { it.id == form.toAccountId }
    val transfer = form.kind == RuleKind.Transfer
    add { AmountRow(if (state.isFx()) "Списать" else "Сумма", from, state.amount(RuleField.Amount), takesFocus) { model.setAmountText(AmountSlot.From, it) } }
    if (state.isFx()) add { AmountRow("Зачислить", to, state.amount(RuleField.ToAmount)) { model.setAmountText(AmountSlot.To, it) } }
    if (form.kind != RuleKind.Debt) {
        add { MenuRow(if (transfer) "Откуда" else "Счёт", from?.name.orEmpty(), choices(accounts, form.accountId, form, model::selectAccount)) }
    }
    if (transfer) add { MenuRow("Куда", to?.name.orEmpty(), choices(accounts.filter { it.id != form.accountId }, form.toAccountId, form, model::selectToAccount)) }
    val mode = form.categoryMode(accounts)
    if (mode != CategoryMode.None) {
        val category = state.data.categories.firstOrNull { it.id == form.categoryId }?.name ?: state.noCategory
        add { LinkRow(if (mode == CategoryMode.Income) "Категория" else "Конверт", category) { onStep(RuleStep.Categories) } }
    }
    if (form.kind == RuleKind.Expense) add { LinkRow("Получатель", state.text(RuleField.Payee)) { onStep(RuleStep.Payee) } }
    add { FieldRow("Комментарий", form.comment, model::setComment) }
}

private fun choices(accounts: List<Account>, chosen: AccountId?, form: RecurringFormState, onSelect: (AccountId) -> Unit): List<MenuChoice> =
    EntryDefaults.orderedAccounts(accounts, emptyList(), setOfNotNull(form.accountId, form.toAccountId))
        .map { account -> MenuChoice(account.name, account.id == chosen) { onSelect(account.id) } }

/** The amount of a field, without the gaps between the thousands until it is typed in: with them a digit less would not be a number. */
internal fun RecurringFormUiState.Ready.amount(field: RuleField): String = text(field).let { if (field in typed) it else ungroupAmount(it) ?: it }

@Composable
private fun AmountRow(title: String, account: Account?, text: String, takesFocus: Boolean = false, onText: (String) -> Unit) = FieldRow(
    listOfNotNull(title, account?.let { currencySymbol(it.currency) }).joinToString(", "),
    text,
    onText,
    placeholder = "0",
    keyboard = FieldKeyboard.Decimal,
    takesFocus = takesFocus,
)

private fun schedule(state: RecurringFormUiState.Ready, model: RecurringFormViewModel, onStep: (RuleStep) -> Unit): List<@Composable () -> Unit> = buildList {
    val form = state.form
    val every = form.rule()?.let { RecurrenceText.describe(it).substringBefore(",") }.orEmpty().replaceFirstChar { it.uppercase() }
    add { StepperRow(every, "Период", onStep = model::changeStep) }
    if (form.interval == PeriodUnit.MONTH && form.calendarMonth) {
        val last = RecurringFormState.LAST_DAY
        val days = listOf(MenuChoice("Последний день", form.monthDay == last) { model.setMonthDay(last) }) +
            (1..MAX_PICKED_DAY).map { day -> MenuChoice("$day-го", form.monthDay == day) { model.setMonthDay(day) } }
        add { MenuRow("Число", if (form.monthDay == last) "последний день" else "${form.monthDay}\u2011го", days) }
    }
    add { LinkRow("Начало", dayText(form.startDate, state.today)) { onStep(RuleStep.Start) } }
    val endings = listOf("Никогда" to RuleEnding.Never, "По дату" to RuleEnding.Date, "После нескольких раз" to RuleEnding.Count)
    val ending = when (form.ending) {
        RuleEnding.Never -> "никогда"
        RuleEnding.Date -> "по дату"
        RuleEnding.Count -> "после ${form.count} ${ruPlural(form.count, "раза", "раз", "раз")}"
    }
    add { MenuRow("Окончание", ending, endings.map { (title, value) -> MenuChoice(title, form.ending == value) { model.setEnding(value) } }) }
    if (form.ending == RuleEnding.Date) add { LinkRow("Последний раз", dayText(form.endDate, state.today)) { onStep(RuleStep.End) } }
    if (form.ending == RuleEnding.Count) add { StepperRow("Сколько раз", "Сколько раз, ${form.count}", onStep = model::changeCount) }
}

private fun dayText(date: LocalDate, today: LocalDate): String = if (date.year == today.year) RuDates.dayMonth(date) else "${RuDates.dayMonth(date)} ${date.year}"

@Composable
private fun Weekdays(chosen: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    val colors = IosTheme.colors
    val style = if (IosTheme.type.large) IosTheme.type.subheadline.copy(fontSize = IosTheme.type.caption.fontSize) else IosTheme.type.subheadline
    Row(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEach { day ->
            val on = day in chosen
            val toggle = {
                Haptics.selection()
                onToggle(day)
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (on) colors.tint else colors.cell)
                    .clickable(interactionSource = null, indication = null, onClick = toggle)
                    .heightIn(min = 44.dp)
                    .clearAndSetSemantics {
                        contentDescription = weekdays[day.ordinal]
                        role = Role.Button
                        selected = on
                        onClick { toggle(); true }
                    },
                contentAlignment = Alignment.Center,
            ) { IosText(RuDates.weekdayShort(day), style.copy(fontWeight = FontWeight.Medium), if (on) colors.onTint else colors.label, maxLines = 1) }
        }
    }
}

private val weekdays = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")
