package app.moneta.feature.operations.recurring

import app.moneta.core.designsystem.component.rememberMtDone
import app.moneta.core.designsystem.component.MtLeaveEditor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.FieldGroup
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.SwitchRow
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryPath
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.text.SectionName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.RecurringFormRoute as RecurringFormDestination
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AccountChips
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.picker.CategoryAllPage
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.emptyTransferTitle
import app.moneta.feature.operations.picker.PayeePickerPage
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.wide.RecurringSection
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private enum class FormPage { Main, Categories, Payee }

private enum class DateTarget { Start, End }

private val kindOptions = listOf("Расход", "Доход", "Перевод")
private val intervalOptions = listOf("День", "Неделя", "Месяц", "Год")
private val unitLabels = mapOf(PeriodUnit.DAY to "дн.", PeriodUnit.WEEK to "нед.", PeriodUnit.MONTH to "мес.", PeriodUnit.YEAR to "год")
private const val AMOUNT_HINT = "При проведении сумму можно поправить"
private const val NEW_FOOTNOTE = "Сама не проводится: в ленте появится в свой день с кнопками «Провести» и «Пропустить»."
private const val EDIT_FOOTNOTE = "Изменения — только для будущих повторов. Уже проведённые операции не меняются."
private const val LAST_DAY_CHIP = "последний день"
private const val MAX_PICKED_DAY = 30
private val FAB_AREA = 96.dp
private val FAB_STACK_AREA = 152.dp

/** [menuInitiallyExpanded] opens the «⋮» menu at once: for the preview of the open menu. */
@Composable
internal fun RecurringFormRoute(navigator: Navigator, route: RecurringFormDestination, menuInitiallyExpanded: Boolean = false) {
    if (isWideLayout()) {
        RecurringSection(
            header = { actions -> MtSectionHeader(SectionName.Recurring.short, onBack = navigator::navigateBack, actions = actions) },
            start = route,
            onStartClosed = navigator::navigateBack,
        )
        return
    }
    val viewModel = koinViewModel<RecurringFormViewModel> { parametersOf(route) }
    val state by viewModel.state.collectAsState()
    MtLeaveEditor((state as? RecurringFormUiState.Ready)?.dirty == true, viewModel::discard, navigator::navigateBack, viewModel.saving)
    val done = rememberMtDone(navigator::navigateBack)
    var page by rememberSaveable { mutableStateOf(FormPage.Main) }
    var menuExpanded by rememberSaveable { mutableStateOf(menuInitiallyExpanded) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        launch { viewModel.messages.collect { snackbar.showSnackbar(it) } }
        launch { viewModel.closed.collect { done() } }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page != FormPage.Main,
        onBackCompleted = { page = FormPage.Main },
    )
    val ready = state as? RecurringFormUiState.Ready
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page == FormPage.Main && ready != null && (ready.keypadVisible || menuExpanded),
        onBackCompleted = {
            if (menuExpanded) menuExpanded = false else viewModel.closeKeypad()
        },
    )
    when {
        page == FormPage.Categories && ready != null -> CategoryAllPage(
            mode = when (ready.form.categoryMode(ready.data.accounts)) {
                CategoryMode.Income -> CategoryPickMode.Income
                CategoryMode.TransferOptional -> CategoryPickMode.TransferOptional
                else -> CategoryPickMode.Expense
            },
            selected = ready.form.categoryId,
            noneTitle = emptyTransferTitle(ready.data.accounts.firstOrNull { it.id == ready.form.toAccountId }),
            onPick = { id: CategoryId? ->
                viewModel.selectCategory(id)
                page = FormPage.Main
            },
            onBack = { page = FormPage.Main },
            onOpenCategories = { navigator.navigateTo(CategoriesRoute) },
        )
        page == FormPage.Payee && ready != null -> PayeePickerPage(
            kind = OperationKind.EXPENSE,
            categoryId = ready.form.categoryId,
            hasPayee = ready.form.payeeId != null,
            onPick = {
                viewModel.applyPayee(it)
                page = FormPage.Main
            },
            onClear = {
                viewModel.clearPayee()
                page = FormPage.Main
            },
            onBack = { page = FormPage.Main },
        )
        else -> FormMain(
            state = state,
            viewModel = viewModel,
            snackbar = snackbar,
            menuExpanded = menuExpanded,
            onMenuExpanded = { menuExpanded = it },
            onClose = navigator::navigateBack,
            onOpenPage = { page = it },
        )
    }
}

@Composable
private fun FormMain(
    state: RecurringFormUiState,
    viewModel: RecurringFormViewModel,
    snackbar: SnackbarHostState,
    menuExpanded: Boolean,
    onMenuExpanded: (Boolean) -> Unit,
    onClose: () -> Unit,
    onOpenPage: (FormPage) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val colors = MonetaTheme.colors
    Box(Modifier.fillMaxSize().background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            when (state) {
                RecurringFormUiState.Loading -> FormHeader(NEW_RULE_TITLE, onClose)
                RecurringFormUiState.NotFound -> {
                    FormHeader("Регулярная", onClose)
                    Text("Правило не найдено", Modifier.padding(Spacing.space4), style = MonetaTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
                is RecurringFormUiState.Ready -> {
                    FormHeader(state.title, onClose)
                    FormBody(state, viewModel, onOpenPage, Modifier.weight(1f))
                    if (state.keypadVisible) {
                        SnackbarHost(snackbar)
                        Column(
                            Modifier.fillMaxWidth().clip(MtShapes.sheet).background(colors.surfaceContainerLow).padding(Spacing.space3),
                        ) {
                            Keypad(
                                onKey = viewModel::onKey,
                                onDone = viewModel::closeKeypad,
                                onClear = viewModel::clearAmount,
                                doneContentDescription = "Готово",
                            )
                        }
                    }
                }
            }
        }
        if (state is RecurringFormUiState.Ready && !state.keypadVisible) {
            if (state.isEdit) {
                MtFabStack(
                    mainText = "Сохранить",
                    mainIcon = "check",
                    onMain = viewModel::save,
                    items = listOf(FabMenuItem("Удалить правило", "delete", danger = true) { confirmDelete = true }),
                    expanded = menuExpanded,
                    onExpandedChange = onMenuExpanded,
                )
            } else {
                MtExtendedFab("Сохранить", viewModel::save, Modifier.align(Alignment.BottomEnd).padding(Spacing.space4), icon = "check")
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (state.isEdit) 144.dp else 96.dp),
            )
        } else if (state !is RecurringFormUiState.Ready) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить правило?") },
            text = { Text("Запланированные повторы пропадут из ленты и бюджета. Проведённые операции останутся.") },
            confirmButton = {
                MtButton("Удалить", { confirmDelete = false; viewModel.delete() }, variant = ButtonVariant.Text, contentColor = colors.error)
            },
            dismissButton = { MtButton("Отмена", { confirmDelete = false }, variant = ButtonVariant.Text) },
        )
    }
}

@Composable
private fun FormHeader(title: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Box(
            Modifier.size(48.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { MtIcon("close", contentDescription = "Закрыть", tint = MonetaTheme.colors.onSurface) }
        Text(
            title,
            style = MonetaTheme.typography.titleLarge,
            color = MonetaTheme.colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FormBody(
    state: RecurringFormUiState.Ready,
    viewModel: RecurringFormViewModel,
    onOpenPage: (FormPage) -> Unit,
    modifier: Modifier,
) {
    val form = state.form
    val data = state.data
    val focusManager = LocalFocusManager.current
    var datePicker by remember { mutableStateOf<DateTarget?>(null) }
    val mode = form.categoryMode(data.accounts)
    val from = data.accounts.firstOrNull { it.id == form.accountId }
    val to = data.accounts.firstOrNull { it.id == form.toAccountId }
    val isFx = form.kind == RuleKind.Transfer && from != null && to != null && from.currency != to.currency
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.space4, end = Spacing.space4, bottom = if (state.isEdit) FAB_STACK_AREA else FAB_AREA),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        if (form.kind != RuleKind.Debt) {
            MtSegmentedButton(
                kindOptions,
                form.kind.ordinal,
                onSelect = { viewModel.setKind(RuleKind.entries[it]) },
            )
        }
        val amountKind = when (form.kind) {
            RuleKind.Income -> AmountFieldKind.Income
            RuleKind.Expense, RuleKind.Debt -> AmountFieldKind.Expense
            RuleKind.Transfer -> AmountFieldKind.Neutral
        }
        if (isFx) {
            AmountField(
                value = form.amount.display,
                currency = EntryUiMapper.currencyLabel(from),
                label = "Списать с",
                kind = AmountFieldKind.Neutral,
                compact = true,
                focused = state.keypadVisible && form.focused == AmountSlot.From,
                showCaret = state.keypadVisible && form.focused == AmountSlot.From,
                caret = form.caretIn(AmountSlot.From),
                onCaret = { position ->
                    focusManager.clearFocus()
                    viewModel.placeCaret(AmountSlot.From, position)
                },
                modifier = Modifier.clickable {
                    focusManager.clearFocus()
                    viewModel.focus(AmountSlot.From)
                },
            )
            AmountField(
                value = form.toAmount.display,
                currency = EntryUiMapper.currencyLabel(to),
                label = "Зачислить на",
                kind = AmountFieldKind.Neutral,
                compact = true,
                focused = state.keypadVisible && form.focused == AmountSlot.To,
                showCaret = state.keypadVisible && form.focused == AmountSlot.To,
                caret = form.caretIn(AmountSlot.To),
                onCaret = { position ->
                    focusManager.clearFocus()
                    viewModel.placeCaret(AmountSlot.To, position)
                },
                hint = AMOUNT_HINT,
                modifier = Modifier.clickable {
                    focusManager.clearFocus()
                    viewModel.focus(AmountSlot.To)
                },
            )
        } else {
            AmountField(
                value = form.amount.display,
                currency = from?.let(EntryUiMapper::currencyLabel).orEmpty(),
                label = "Сумма",
                kind = amountKind,
                showCaret = state.keypadVisible,
                caret = form.caretIn(AmountSlot.From),
                onCaret = { position ->
                    focusManager.clearFocus()
                    viewModel.placeCaret(AmountSlot.From, position)
                },
                hint = AMOUNT_HINT,
                modifier = Modifier.clickable {
                    focusManager.clearFocus()
                    viewModel.openKeypad()
                },
            )
        }
        if (form.kind == RuleKind.Transfer) {
            val keep = setOfNotNull(form.accountId, form.toAccountId)
            val ordered = EntryDefaults.orderedAccounts(data.accounts, emptyList(), keep)
            Text("Откуда", style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
            AccountChips(ordered.map { chip(it.id, it.name, it.type.iconName(), it.id == form.accountId) }, viewModel::selectAccount)
            Text("Куда", style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
            AccountChips(ordered.map { chip(it.id, it.name, it.type.iconName(), it.id == form.toAccountId) }, viewModel::selectToAccount)
        } else if (form.kind != RuleKind.Debt) {
            val ordered = EntryDefaults.orderedAccounts(data.accounts, emptyList(), setOfNotNull(form.accountId)).sortedBy { !it.inBudget }
            AccountChips(ordered.map { chip(it.id, it.name, it.type.iconName(), it.id == form.accountId) }, viewModel::selectAccount)
        }
        FieldGroup {
            if (mode != CategoryMode.None) {
                val category = form.categoryId?.let { id -> data.categories.firstOrNull { it.id == id } }
                val byId = data.categories.associateBy { it.id }
                if (mode == CategoryMode.TransferOptional) {
                    Text("Из какого конверта", style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
                }
                LinkField(
                    icon = category?.let { categoryVisualOf(it, byId).icon } ?: "category",
                    text = category?.let { categoryPath(it, byId) }
                        ?: if (mode == CategoryMode.TransferOptional) emptyTransferTitle(to) else NO_CATEGORY_TITLE,
                    onClick = { onOpenPage(FormPage.Categories) },
                )
            }
            if (form.kind == RuleKind.Expense) {
                LinkField(
                    icon = "storefront",
                    text = data.payees.firstOrNull { it.id == form.payeeId }?.name.orEmpty(),
                    onClick = { onOpenPage(FormPage.Payee) },
                    placeholder = "Получатель",
                )
            }
            app.moneta.core.designsystem.component.TextInputField(
                "notes",
                form.comment,
                viewModel::setComment,
                modifier = Modifier.onFocusChanged { viewModel.onCommentFocus(it.hasFocus) },
                placeholder = "Комментарий",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )
        }

        Text(
            "Повтор",
            style = MonetaTheme.typography.labelMedium,
            color = MonetaTheme.colors.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.space1),
        )
        MtSegmentedButton(
            intervalOptions,
            form.interval.ordinal,
            onSelect = { viewModel.setInterval(PeriodUnit.entries[it]) },
            showCheck = false,
        )
        RepeatRow(form, viewModel)
        ScheduleDetails(form, viewModel, onPickYearDate = { datePicker = DateTarget.Start })
        EndingGroup(form, viewModel, onPickStart = { datePicker = DateTarget.Start }, onPickEnd = { datePicker = DateTarget.End })
        NextDates(form, state)
    }
    when (datePicker) {
        DateTarget.Start -> RuDatePickerDialog(form.startDate, onPick = viewModel::setStartDate, onDismiss = { datePicker = null })
        DateTarget.End -> RuDatePickerDialog(form.endDate, onPick = viewModel::setEndDate, onDismiss = { datePicker = null })
        null -> Unit
    }
}

private fun chip(id: app.moneta.core.model.account.AccountId, name: String, icon: String, selected: Boolean) =
    AccountChipUi(id, name, icon, selected)

@Composable
private fun RepeatRow(form: RecurringFormState, viewModel: RecurringFormViewModel) {
    val colors = MonetaTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        Text("Раз в", style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
        Stepper(form.shownStep, onMinus = { viewModel.changeStep(-1) }, onPlus = { viewModel.changeStep(1) })
        val unit = if (form.byDays) "дн." else unitLabels.getValue(form.interval)
        Text(unit, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
    }
}

@Composable
private fun Stepper(value: Int, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier, minDescription: String = "Меньше", plusDescription: String = "Больше") {
    val colors = MonetaTheme.colors
    Row(
        modifier.height(40.dp).clip(MtShapes.full).border(1.dp, colors.outline, MtShapes.full),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("remove", minDescription, onMinus)
        Text(
            value.toString(),
            style = MonetaTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurface,
            modifier = Modifier.defaultMinSize(minWidth = 20.dp),
            maxLines = 1,
        )
        StepButton("add", plusDescription, onPlus)
    }
}

@Composable
private fun StepButton(icon: String, description: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        MtIcon(icon, contentDescription = description, size = 20.dp, tint = MonetaTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun ScheduleDetails(form: RecurringFormState, viewModel: RecurringFormViewModel, onPickYearDate: () -> Unit) {
    val colors = MonetaTheme.colors
    when (form.interval) {
        PeriodUnit.WEEK -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DayOfWeek.entries.forEach { day ->
                WeekdayCircle(
                    label = RuDates.weekdayShort(day).replaceFirstChar { it.uppercase() },
                    selected = day in form.weekdays,
                    onClick = { viewModel.toggleWeekday(day) },
                )
            }
        }
        PeriodUnit.MONTH -> {
            SwitchRow(
                title = "Календарный месяц",
                checked = form.calendarMonth,
                onCheckedChange = viewModel::setCalendarMonth,
                subtitle = if (form.calendarMonth) {
                    "в одно и то же число, длина месяца не важна"
                } else {
                    "ровно через N дней — для подписок на 28 или 30 дней"
                },
            )
            if (form.calendarMonth) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                    Text("Число", style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    MonthDayChip(form.monthDay, onPick = viewModel::setMonthDay)
                    MtFilterChip(
                        LAST_DAY_CHIP,
                        selected = form.monthDay == RecurringFormState.LAST_DAY,
                        onClick = { viewModel.setMonthDay(RecurringFormState.LAST_DAY) },
                    )
                }
            }
        }
        PeriodUnit.YEAR -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
            Text("Дата", style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            MtFilterChip(RuDates.dayMonth(form.startDate), selected = true, onClick = onPickYearDate, leadingIcon = "calendar_today")
        }
        PeriodUnit.DAY -> Unit
    }
}

@Composable
private fun MonthDayChip(day: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val last = day == RecurringFormState.LAST_DAY
    Box {
        MtFilterChip(if (last) "число" else "$day-го", selected = !last, onClick = { open = true }, dropdown = true)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (1..MAX_PICKED_DAY).forEach { value ->
                DropdownMenuItem(
                    text = { Text("$value-го") },
                    onClick = {
                        open = false
                        onPick(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun WeekdayCircle(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Box(
        Modifier
            .size(44.dp)
            .clip(MtShapes.full)
            .background(if (selected) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .then(if (selected) Modifier else Modifier.border(1.dp, colors.outlineVariant, MtShapes.full))
            .clickable(role = Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MonetaTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun EndingGroup(form: RecurringFormState, viewModel: RecurringFormViewModel, onPickStart: () -> Unit, onPickEnd: () -> Unit) {
    FieldGroup {
        ValueRow("event", "Начало", fullDate(form.startDate), onPickStart)
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon("event_busy", tint = MonetaTheme.colors.onSurfaceVariant)
            Text("Окончание", style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MtFilterChip("никогда", form.ending == RuleEnding.Never, { viewModel.setEnding(RuleEnding.Never) }, compact = true)
                MtFilterChip("дата", form.ending == RuleEnding.Date, { viewModel.setEnding(RuleEnding.Date) }, compact = true)
                MtFilterChip("N раз", form.ending == RuleEnding.Count, { viewModel.setEnding(RuleEnding.Count) }, compact = true)
            }
        }
        if (form.ending == RuleEnding.Date) ValueRow(null, "Последний повтор", fullDate(form.endDate), onPickEnd)
        if (form.ending == RuleEnding.Count) {
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp))
                Text("Сколько раз", style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                Stepper(form.count, onMinus = { viewModel.changeCount(-1) }, onPlus = { viewModel.changeCount(1) })
            }
        }
    }
}

@Composable
private fun ValueRow(icon: String?, label: String, value: String, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) MtIcon(icon, tint = colors.onSurfaceVariant) else Box(Modifier.size(24.dp))
        Text(label, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
    }
}

private fun fullDate(date: LocalDate): String = "${RuDates.dayMonth(date)} ${date.year}"

@Composable
private fun NextDates(form: RecurringFormState, state: RecurringFormUiState.Ready) {
    val planned = MonetaTheme.extendedColors.planned
    Column(
        Modifier
            .fillMaxWidth()
            .dashedBorder(1.5.dp, planned, MtShapes.md)
            .padding(Spacing.space3),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            MtIcon(MtIcons.PLANNED, size = 18.dp, tint = planned)
            Text(
                "Ближайшие: ${form.nextDates(state.datesFrom)}",
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = planned,
            )
        }
        Text(
            if (state.isEdit) EDIT_FOOTNOTE else NEW_FOOTNOTE,
            style = MonetaTheme.typography.bodySmall,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
    }
}
