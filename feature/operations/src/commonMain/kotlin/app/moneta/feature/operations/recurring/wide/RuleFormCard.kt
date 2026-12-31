package app.moneta.feature.operations.recurring.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.LocalFormLabels
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtFormHeader
import app.moneta.core.designsystem.component.MtFormLabels
import app.moneta.core.designsystem.component.MtFormState
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtMultiChipsFormField
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtSwitchFormField
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.emptyTransferTitle
import app.moneta.feature.operations.recurring.CALENDAR_MONTH_LABEL
import app.moneta.feature.operations.recurring.COUNT_LABEL
import app.moneta.feature.operations.recurring.DELETE_RULE
import app.moneta.feature.operations.recurring.ENDING_LABEL
import app.moneta.feature.operations.recurring.END_DATE_LABEL
import app.moneta.feature.operations.recurring.EVERY_DAYS_LABEL
import app.moneta.feature.operations.recurring.EVERY_LABEL
import app.moneta.feature.operations.recurring.LAST_DAY_TITLE
import app.moneta.feature.operations.recurring.MONTH_DAY_LABEL
import app.moneta.feature.operations.recurring.NEW_RULE_TITLE
import app.moneta.feature.operations.recurring.START_LABEL
import app.moneta.feature.operations.recurring.UNIT_LABEL
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.RuleOutcome
import app.moneta.feature.operations.recurring.endingTitle
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import app.moneta.feature.operations.recurring.unitTitles
import app.moneta.feature.operations.table.logic.CategoryMenu
import kotlinx.datetime.DayOfWeek
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private const val SUGGESTIONS = 5
private const val MAX_PICKED_DAY = 30

private val kinds = listOf(RuleKind.Expense, RuleKind.Income, RuleKind.Transfer)

/** The form of a rule of [route] in the card: [onSaved] after «Сохранить», [onClosed] when the card has nothing to show. */
@Composable
fun RuleFormCard(route: RecurringFormRoute, onSaved: (RecurringOperationId) -> Unit, onClosed: () -> Unit) {
    val viewModel = koinViewModel<RecurringFormViewModel> { parametersOf(route) }
    LaunchedEffect(viewModel) { viewModel.followStored() }
    when (val state = viewModel.state.collectAsState().value) {
        RecurringFormUiState.Loading -> Column(Modifier.fillMaxSize()) { MtCardHeader(NEW_RULE_TITLE, onClosed) }
        RecurringFormUiState.NotFound -> Column(Modifier.fillMaxSize()) {
            MtCardHeader("Регулярная", onClosed)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Note("Правило не найдено")
                WideButton("Закрыть", onClosed, style = WideButtonStyle.Outlined)
            }
        }
        is RecurringFormUiState.Ready -> RuleForm(state, viewModel, onSaved, onClosed)
    }
}

@Composable
private fun RuleForm(
    state: RecurringFormUiState.Ready,
    viewModel: RecurringFormViewModel,
    onSaved: (RecurringOperationId) -> Unit,
    onClosed: () -> Unit,
) {
    val form = rememberMtFormState()
    // Ctrl/Cmd+Z now means this save, which has no step to undo yet, not the edit before.
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && form.saving }
    var invalid by remember { mutableStateOf<RuleOutcome.Invalid?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    // Whatever is changed, the complaint about what was there is over.
    LaunchedEffect(state.form.copy(payeeId = null), state.typed) {
        invalid = null
        failure = null
    }
    val remove: (@Composable RowScope.() -> Unit)? = if (!state.isEdit) {
        null
    } else {
        { WideIconButton("delete", DELETE_RULE, { viewModel.remove { error -> if (error == null) onClosed() else failure = error } }) }
    }
    CompositionLocalProvider(LocalFormLabels provides MtFormLabels.Start) {
        MtCardForm(
            title = state.title,
            dirty = state.dirty,
            onSave = {
                invalid = null
                failure = null
                viewModel.submit { outcome ->
                    when (outcome) {
                        is RuleOutcome.Saved -> form.saved { onSaved(outcome.id) }
                        is RuleOutcome.Invalid -> {
                            invalid = outcome
                            form.failed(outcome.field.name)
                        }
                        is RuleOutcome.Failed -> {
                            failure = outcome.text
                            form.failed()
                        }
                    }
                }
            },
            onClose = onClosed,
            state = form,
            headerActions = remove,
        ) {
            Fields(state, viewModel, form) { field -> invalid?.takeIf { it.field == field }?.text }
            failure?.let { Note(it, error = true) }
        }
    }
}

@Composable
private fun Fields(
    state: RecurringFormUiState.Ready,
    viewModel: RecurringFormViewModel,
    form: MtFormState,
    error: (RuleField) -> String?,
) {
    val rule = state.form
    val accounts = state.data.accounts
    val from = accounts.firstOrNull { it.id == rule.accountId }
    val to = accounts.firstOrNull { it.id == rule.toAccountId }
    val isFx = rule.kind == RuleKind.Transfer && from != null && to != null && from.currency != to.currency

    if (rule.kind != RuleKind.Debt) {
        MtSegmentedButton(kinds.map(::kindTitle), kinds.indexOf(rule.kind), onSelect = { viewModel.setKind(kinds[it]) }, showCheck = false)
    }
    MtTextFormField(
        label = if (from == null) "Сумма" else "Сумма, ${currencySymbol(from.currency)}",
        value = state.text(RuleField.Amount),
        onValueChange = { viewModel.setAmountText(AmountSlot.From, it) },
        modifier = Modifier.formField(form, RuleField.Amount.name, first = !state.isEdit),
        placeholder = "0",
        error = error(RuleField.Amount),
        keyboardType = KeyboardType.Decimal,
    )
    AccountField(
        if (rule.kind == RuleKind.Transfer) "Откуда" else "Счёт",
        from,
        accounts,
        viewModel::selectAccount,
        Modifier.formField(form, RuleField.Account.name),
        error(RuleField.Account),
        // A debt keeps its account.
        enabled = rule.kind != RuleKind.Debt,
    )
    if (rule.kind == RuleKind.Transfer) {
        AccountField("Куда", to, accounts, viewModel::selectToAccount, Modifier.formField(form, RuleField.ToAccount.name), error(RuleField.ToAccount))
        if (isFx) {
            MtTextFormField(
                label = "Зачислить, ${currencySymbol(to!!.currency)}",
                value = state.text(RuleField.ToAmount),
                onValueChange = { viewModel.setAmountText(AmountSlot.To, it) },
                modifier = Modifier.formField(form, RuleField.ToAmount.name),
                placeholder = "0",
                error = error(RuleField.ToAmount),
                keyboardType = KeyboardType.Decimal,
            )
        }
    }
    CategoryField(state, viewModel)
    if (rule.kind == RuleKind.Expense) PayeeField(state, viewModel, form)
    MtTextFormField("Комментарий", rule.comment, viewModel::setComment, Modifier.formField(form, "comment"))

    MtFormHeader("Повтор")
    MtTextFormField(
        label = if (rule.byDays) EVERY_DAYS_LABEL else EVERY_LABEL,
        value = state.text(RuleField.Step),
        onValueChange = viewModel::setStepText,
        modifier = Modifier.formField(form, RuleField.Step.name),
        error = error(RuleField.Step),
        keyboardType = KeyboardType.Number,
    )
    MtMenuFormField(
        label = UNIT_LABEL,
        value = unitTitles[rule.interval.ordinal],
        entries = PeriodUnit.entries.map { unit -> MtMenuEntry.Item(unitTitles[unit.ordinal], selected = unit == rule.interval) { viewModel.setInterval(unit) } },
    )
    if (rule.interval == PeriodUnit.WEEK) {
        MtMultiChipsFormField("Дни недели", DayOfWeek.entries, rule.weekdays, viewModel::toggleWeekday, ::weekdayTitle)
    }
    if (rule.interval == PeriodUnit.MONTH) {
        MtSwitchFormField(CALENDAR_MONTH_LABEL, rule.calendarMonth, viewModel::setCalendarMonth)
    }
    if (rule.interval == PeriodUnit.MONTH && rule.calendarMonth) {
        MtMenuFormField(
            label = MONTH_DAY_LABEL,
            value = monthDayTitle(rule.monthDay),
            entries = ((1..MAX_PICKED_DAY) + RecurringFormState.LAST_DAY).map { day ->
                MtMenuEntry.Item(monthDayTitle(day), selected = day == rule.monthDay) { viewModel.setMonthDay(day) }
            },
        )
    }
    MtDateFormField(
        label = START_LABEL,
        text = state.text(RuleField.StartDate),
        onValueChange = viewModel::setStartDateText,
        today = state.today,
        modifier = Modifier.formField(form, RuleField.StartDate.name),
        error = error(RuleField.StartDate),
    )
    MtMenuFormField(
        label = ENDING_LABEL,
        value = endingTitle(rule.ending),
        entries = RuleEnding.entries.map { ending -> MtMenuEntry.Item(endingTitle(ending), selected = ending == rule.ending) { viewModel.setEnding(ending) } },
    )
    if (rule.ending == RuleEnding.Date) {
        MtDateFormField(
            label = END_DATE_LABEL,
            text = state.text(RuleField.EndDate),
            onValueChange = viewModel::setEndDateText,
            today = state.today,
            modifier = Modifier.formField(form, RuleField.EndDate.name),
            error = error(RuleField.EndDate),
        )
    }
    if (rule.ending == RuleEnding.Count) {
        MtTextFormField(
            label = COUNT_LABEL,
            value = state.text(RuleField.Count),
            onValueChange = viewModel::setCountText,
            modifier = Modifier.formField(form, RuleField.Count.name),
            error = error(RuleField.Count),
            keyboardType = KeyboardType.Number,
        )
    }
    val planned = MonetaTheme.extendedColors.planned
    Text(
        "Ближайшие: ${rule.nextDates(state.datesFrom)}",
        Modifier.fillMaxWidth().dashedBorder(1.5.dp, planned, MtShapes.md).padding(12.dp),
        style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
        color = planned,
    )
}

private fun monthDayTitle(day: Int): String = if (day == RecurringFormState.LAST_DAY) LAST_DAY_TITLE else "$day-го"

@Composable
private fun AccountField(
    label: String,
    selected: Account?,
    accounts: List<Account>,
    onPick: (AccountId) -> Unit,
    modifier: Modifier,
    error: String?,
    enabled: Boolean = true,
) {
    val keep = setOfNotNull(selected?.id)
    val entries = EntryDefaults.orderedAccounts(accounts, emptyList(), keep).map { account ->
        MtMenuEntry.Item(account.name, selected = account.id == selected?.id) { onPick(account.id) }
    }
    MtMenuFormField(label, selected?.name.orEmpty(), entries, modifier, placeholder = "Выберите", error = error, enabled = enabled)
}

@Composable
private fun CategoryField(state: RecurringFormUiState.Ready, viewModel: RecurringFormViewModel) {
    val rule = state.form
    val mode = rule.categoryMode(state.data.accounts)
    if (mode == CategoryMode.None) return
    val categories = state.data.categories
    val transfer = mode == CategoryMode.TransferOptional
    val noneTitle = if (transfer) emptyTransferTitle(state.data.accounts.firstOrNull { it.id == rule.toAccountId }) else NO_CATEGORY_TITLE
    val extended = MonetaTheme.extendedColors
    val entries = CategoryMenu.entries(
        mode = mode,
        categories = categories,
        current = rule.categoryId,
        envelopes = emptyMap(),
        colorOf = { extended.category(it) },
        noneTitle = noneTitle,
        onPick = viewModel::selectCategory,
    )
    MtMenuFormField(
        label = if (transfer) "Из какого конверта" else "Категория",
        value = rule.categoryId?.let { id -> categories.firstOrNull { it.id == id } }?.name ?: noneTitle,
        entries = entries,
        sign = CategoryMenu.sign(categories, rule.categoryId).icon,
        signColor = extended.category(CategoryMenu.sign(categories, rule.categoryId).color),
        searchHint = "Категория: начните печатать",
    )
}

/** The name is typed; up to [SUGGESTIONS] payees that hold it are offered, a new one is created on «Сохранить». */
@Composable
private fun PayeeField(state: RecurringFormUiState.Ready, viewModel: RecurringFormViewModel, form: MtFormState) {
    val text = state.text(RuleField.Payee)
    MtTextFormField("Получатель", text, viewModel::setPayeeText, Modifier.formField(form, RuleField.Payee.name))
    val typed = text.trim()
    if (typed.isEmpty() || state.form.payeeId != null) return
    val found = state.data.payees.filter { it.name.contains(typed, ignoreCase = true) }.take(SUGGESTIONS)
    if (found.isNotEmpty()) {
        MtChipsFormField("Подсказки", found.map { it.name }, null, viewModel::setPayeeText, { it })
    }
}

@Composable
private fun Note(text: String, error: Boolean = false) {
    Text(
        withCurrencyGlyphs(text),
        style = MonetaTheme.typography.bodySmall,
        color = if (error) MonetaTheme.colors.error else MonetaTheme.colors.onSurfaceVariant,
    )
}

private fun kindTitle(kind: RuleKind): String = when (kind) {
    RuleKind.Expense, RuleKind.Debt -> "Расход"
    RuleKind.Income -> "Доход"
    RuleKind.Transfer -> "Перевод"
}

private fun weekdayTitle(day: DayOfWeek): String = RuDates.weekdayShort(day).replaceFirstChar { it.uppercase() }
