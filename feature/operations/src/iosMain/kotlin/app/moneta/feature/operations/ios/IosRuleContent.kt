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
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.MenuRow
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.StepperRow
import app.moneta.core.designsystem.ios.SwitchRow
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.recurring.CALENDAR_MONTH_LABEL
import app.moneta.feature.operations.recurring.COUNT_LABEL
import app.moneta.feature.operations.recurring.DELETE_RULE
import app.moneta.feature.operations.recurring.ENDING_LABEL
import app.moneta.feature.operations.recurring.END_DATE_LABEL
import app.moneta.feature.operations.recurring.LAST_DAY_TITLE
import app.moneta.feature.operations.recurring.MONTH_DAY_LABEL
import app.moneta.feature.operations.recurring.START_LABEL
import app.moneta.feature.operations.recurring.endingTitle
import app.moneta.feature.operations.recurring.everyText
import app.moneta.feature.operations.recurring.unitTitles
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

private val kinds = listOf("Расход", "Доход", "Перевод")
private const val MAX_PICKED_DAY = 30

/** A rule: what is paid, how often and until when; the nearest days follow every change. */
@Composable
internal fun RuleForm(link: ScrollLink, state: RecurringFormUiState.Ready, model: RecurringFormViewModel, onStep: (RuleStep) -> Unit) {
    val form = state.form
    FormColumn(link) {
        Column {
            if (form.kind != RuleKind.Debt) {
                NativeSegments(kinds, form.kind.ordinal, { model.setKind(RuleKind.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
                Spacer(Modifier.height(16.dp))
            }
            Amounts(state, onStep)
            Rows(payment(state, model, onStep))
            GroupHeader("Повтор", null)
            NativeSegments(unitTitles, form.interval.ordinal, { model.setInterval(PeriodUnit.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
            Spacer(Modifier.height(12.dp))
            if (form.interval == PeriodUnit.WEEK) Weekdays(form.weekdays, model::toggleWeekday)
            Rows(schedule(state, model, onStep))
            Spacer(Modifier.height(16.dp))
            NextDates(state)
            if (state.isEdit) DeleteRow(DELETE_RULE) { onStep(RuleStep.Delete) }
        }
    }
}

/** The cards of the amounts: a tap opens the sheet with the keypad. */
@Composable
private fun Amounts(state: RecurringFormUiState.Ready, onStep: (RuleStep) -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val slots = if (state.isFx()) listOf(AmountSlot.From, AmountSlot.To) else listOf(AmountSlot.From)
    slots.forEach { slot ->
        val field = state.amountField(slot)
        AmountCard(field, focused = false, size = if (slots.size == 1) 38f else 32f, balance = null, onPlace = { _, _ -> onStep(slot.step) }) { Currency(field) }
    }
}

private val AmountSlot.step: RuleStep get() = if (this == AmountSlot.From) RuleStep.Amount else RuleStep.ToAmount

/** The amount of [slot] as its card shows it. */
internal fun RecurringFormUiState.Ready.amountField(slot: AmountSlot): AmountFieldUi {
    val account = data.accounts.firstOrNull { it.id == if (slot == AmountSlot.From) form.accountId else form.toAccountId }
    return AmountFieldUi(
        label = when {
            !isFx() -> "Сумма"
            slot == AmountSlot.From -> "Списать с"
            else -> "Зачислить на"
        },
        labelEnd = null,
        value = form.amountOf(slot).display,
        currency = account?.let(EntryUiMapper::currencyLabel).orEmpty(),
        kind = when (form.kind) {
            RuleKind.Income -> AmountFieldKind.Income
            RuleKind.Expense, RuleKind.Debt -> AmountFieldKind.Expense
            RuleKind.Transfer -> AmountFieldKind.Neutral
        },
        caret = form.caretIn(slot),
    )
}

@Composable
private fun NextDates(state: RecurringFormUiState.Ready) = GroupCell(RowPlace.Single) {
    val planned = IosTheme.colors.planned
    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MtIcon(MtIcons.PLANNED, size = 20.dp, tint = planned)
        IosText("Ближайшие: ${state.form.nextDates(state.datesFrom)}", IosTheme.type.body.copy(fontWeight = FontWeight.Medium), planned)
    }
}

@Composable
private fun Rows(rows: List<@Composable () -> Unit>) = rows.forEachIndexed { index, row -> GroupCell(RowPlace.of(index, rows.size)) { row() } }

private fun payment(
    state: RecurringFormUiState.Ready,
    model: RecurringFormViewModel,
    onStep: (RuleStep) -> Unit,
): List<@Composable () -> Unit> = buildList {
    val form = state.form
    val accounts = state.data.accounts
    val from = accounts.firstOrNull { it.id == form.accountId }
    val to = accounts.firstOrNull { it.id == form.toAccountId }
    val transfer = form.kind == RuleKind.Transfer
    if (form.kind != RuleKind.Debt) {
        add { MenuRow(if (transfer) "Откуда" else "Счёт", from?.name.orEmpty(), choices(accounts, form.accountId, form, model::selectAccount)) }
    }
    if (transfer) add { MenuRow("Куда", to?.name.orEmpty(), choices(accounts.filter { it.id != form.accountId }, form.toAccountId, form, model::selectToAccount)) }
    val mode = form.categoryMode(accounts)
    if (mode != CategoryMode.None) {
        val category = state.data.categories.firstOrNull { it.id == form.categoryId }?.name ?: state.noCategory
        add { LinkRow(if (mode == CategoryMode.TransferOptional) "Конверт" else "Категория", category) { onStep(RuleStep.Categories) } }
    }
    if (form.kind == RuleKind.Expense) add { LinkRow("Получатель", state.text(RuleField.Payee)) { onStep(RuleStep.Payee) } }
    add { FieldRow("Комментарий", form.comment, model::setComment, placeholder = "Не указан") }
}

private fun choices(accounts: List<Account>, chosen: AccountId?, form: RecurringFormState, onSelect: (AccountId) -> Unit): List<MenuChoice> =
    EntryDefaults.orderedAccounts(accounts, emptyList(), setOfNotNull(form.accountId, form.toAccountId))
        .map { account -> MenuChoice(account.name, account.id == chosen) { onSelect(account.id) } }

private fun schedule(state: RecurringFormUiState.Ready, model: RecurringFormViewModel, onStep: (RuleStep) -> Unit): List<@Composable () -> Unit> = buildList {
    val form = state.form
    add { StepperRow(everyText(form), "Период", onStep = model::changeStep) }
    if (form.interval == PeriodUnit.MONTH) add { SwitchRow(CALENDAR_MONTH_LABEL, form.calendarMonth, model::setCalendarMonth) }
    if (form.interval == PeriodUnit.MONTH && form.calendarMonth) {
        val last = RecurringFormState.LAST_DAY
        val days = listOf(MenuChoice(LAST_DAY_TITLE.replaceFirstChar { it.uppercase() }, form.monthDay == last) { model.setMonthDay(last) }) +
            (1..MAX_PICKED_DAY).map { day -> MenuChoice("$day-го", form.monthDay == day) { model.setMonthDay(day) } }
        add { MenuRow(MONTH_DAY_LABEL, if (form.monthDay == last) LAST_DAY_TITLE else "${form.monthDay}\u2011го", days) }
    }
    add { LinkRow(START_LABEL, dayText(form.startDate, state.today)) { onStep(RuleStep.Start) } }
    val ending = if (form.ending == RuleEnding.Count) "${form.count} ${ruPlural(form.count, "раз", "раза", "раз")}" else endingTitle(form.ending)
    add { MenuRow(ENDING_LABEL, ending, RuleEnding.entries.map { value -> MenuChoice(endingTitle(value), form.ending == value) { model.setEnding(value) } }) }
    if (form.ending == RuleEnding.Date) add { LinkRow(END_DATE_LABEL, dayText(form.endDate, state.today)) { onStep(RuleStep.End) } }
    if (form.ending == RuleEnding.Count) add { StepperRow(COUNT_LABEL, "$COUNT_LABEL, ${form.count}", onStep = model::changeCount) }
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
