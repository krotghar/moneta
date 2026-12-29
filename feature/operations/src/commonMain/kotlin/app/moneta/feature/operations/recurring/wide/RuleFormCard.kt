package app.moneta.feature.operations.recurring.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtFormHeader
import app.moneta.core.designsystem.component.MtFormPair
import app.moneta.core.designsystem.component.MtFormState
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtMultiChipsFormField
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.mapping.categoryPath
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.emptyTransferTitle
import app.moneta.feature.operations.recurring.NEW_RULE_TITLE
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.RuleOutcome
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import app.moneta.feature.operations.table.logic.CategoryMenu
import kotlinx.datetime.DayOfWeek
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private const val NEW_FOOTNOTE = "Сама не проводится: в операциях появится с кнопками «Провести» и «Пропустить»."
private const val EDIT_FOOTNOTE = "Изменения только для будущих повторов."
private const val NEXT_DATES = 4
private const val SUGGESTIONS = 5

private val kinds = listOf(RuleKind.Expense, RuleKind.Income, RuleKind.Transfer)
private val units = listOf(PeriodUnit.DAY, PeriodUnit.WEEK, PeriodUnit.MONTH, PeriodUnit.YEAR)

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
        {
            WideButton("Удалить", { viewModel.remove { error -> if (error == null) onClosed() else failure = error } }, style = WideButtonStyle.Text)
            failure?.let { Note(it, error = true) }
        }
    }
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
        idleActions = remove,
    ) {
        Fields(state, viewModel, form) { field -> invalid?.takeIf { it.field == field }?.text }
        if (state.dirty || !state.isEdit) failure?.let { Note(it, error = true) }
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
        MtChipsFormField("Тип", kinds, rule.kind, viewModel::setKind, ::kindTitle)
    }
    MtFormPair {
        MtTextFormField(
            label = if (from == null) "Сумма" else "Сумма, ${currencySymbol(from.currency)}",
            value = state.text(RuleField.Amount),
            onValueChange = { viewModel.setAmountText(AmountSlot.From, it) },
            modifier = Modifier.weight(1f).formField(form, RuleField.Amount.name, first = !state.isEdit),
            placeholder = "0",
            error = error(RuleField.Amount),
            keyboardType = KeyboardType.Decimal,
        )
        val incoming = rule.kind == RuleKind.Income || (rule.kind == RuleKind.Debt && rule.debt?.direction != DebtDirection.GIVEN)
        AccountField(
            if (incoming) "На счёт" else "Со счёта",
            from,
            accounts,
            viewModel::selectAccount,
            Modifier.weight(1f).formField(form, RuleField.Account.name),
            error(RuleField.Account),
            // A debt keeps its account.
            enabled = rule.kind != RuleKind.Debt,
        )
    }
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
        label = "Раз в",
        value = state.text(RuleField.Step),
        onValueChange = viewModel::setStepText,
        modifier = Modifier.formField(form, RuleField.Step.name),
        error = error(RuleField.Step),
        keyboardType = KeyboardType.Number,
    )
    MtChipsFormField("Единица", units, rule.interval, viewModel::setInterval, ::unitTitle)
    if (rule.interval == PeriodUnit.WEEK) {
        MtMultiChipsFormField("Дни недели", DayOfWeek.entries, rule.weekdays, viewModel::toggleWeekday, ::weekdayTitle)
    }
    MtFormPair {
        if (rule.interval == PeriodUnit.MONTH) {
            MtTextFormField(
                label = "Число месяца",
                value = state.text(RuleField.MonthDay),
                onValueChange = viewModel::setMonthDayText,
                modifier = Modifier.weight(1f).formField(form, RuleField.MonthDay.name),
                error = error(RuleField.MonthDay),
                hint = "31 — последний день",
                keyboardType = KeyboardType.Number,
            )
        }
        MtDateFormField(
            label = "Начало",
            text = state.text(RuleField.StartDate),
            onValueChange = viewModel::setStartDateText,
            today = state.today,
            modifier = Modifier.weight(1f).formField(form, RuleField.StartDate.name),
            error = error(RuleField.StartDate),
        )
    }
    MtChipsFormField("Окончание", RuleEnding.entries, rule.ending, viewModel::setEnding, ::endingTitle)
    if (rule.ending == RuleEnding.Date) {
        MtDateFormField(
            label = "Последний повтор",
            text = state.text(RuleField.EndDate),
            onValueChange = viewModel::setEndDateText,
            today = state.today,
            modifier = Modifier.formField(form, RuleField.EndDate.name),
            error = error(RuleField.EndDate),
        )
    }
    if (rule.ending == RuleEnding.Count) {
        MtTextFormField(
            label = "Сколько раз",
            value = state.text(RuleField.Count),
            onValueChange = viewModel::setCountText,
            modifier = Modifier.formField(form, RuleField.Count.name),
            error = error(RuleField.Count),
            keyboardType = KeyboardType.Number,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Ближайшие: ${rule.nextDates(state.datesFrom, NEXT_DATES)}",
            style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MonetaTheme.extendedColors.planned,
        )
        Note(if (state.isEdit) EDIT_FOOTNOTE else NEW_FOOTNOTE)
    }
}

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
    val byId = categories.associateBy { it.id }
    val transfer = mode == CategoryMode.TransferOptional
    val noneTitle = if (transfer) emptyTransferTitle(state.data.accounts.firstOrNull { it.id == rule.toAccountId }) else NO_CATEGORY_TITLE
    val extended = MonetaTheme.extendedColors
    val entries = CategoryMenu.entries(
        mode = mode,
        categories = categories,
        current = rule.categoryId,
        guess = null,
        envelopes = emptyMap(),
        colorOf = { extended.category(it) },
        noneTitle = noneTitle,
        onPick = viewModel::selectCategory,
    )
    MtMenuFormField(
        label = if (transfer) "Из какого конверта" else "Категория",
        value = rule.categoryId?.let { id -> byId[id] }?.let { categoryPath(it, byId) } ?: noneTitle,
        entries = entries,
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

private fun unitTitle(unit: PeriodUnit): String = when (unit) {
    PeriodUnit.DAY -> "дн."
    PeriodUnit.WEEK -> "нед."
    PeriodUnit.MONTH -> "мес."
    PeriodUnit.YEAR -> "г."
}

private fun weekdayTitle(day: DayOfWeek): String = RuDates.weekdayShort(day).replaceFirstChar { it.uppercase() }

private fun endingTitle(ending: RuleEnding): String = when (ending) {
    RuleEnding.Never -> "Без срока"
    RuleEnding.Date -> "До даты"
    RuleEnding.Count -> "Число раз"
}
