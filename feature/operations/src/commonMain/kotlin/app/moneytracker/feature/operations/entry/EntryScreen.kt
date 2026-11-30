package app.moneytracker.feature.operations.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryPicker
import app.moneytracker.core.designsystem.component.FieldGroup
import app.moneytracker.core.designsystem.component.Keypad
import app.moneytracker.core.designsystem.component.LinkField
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.component.TagsField
import app.moneytracker.core.designsystem.component.TextInputField
import app.moneytracker.core.designsystem.component.AmountField
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.navigation.CategoriesRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.EntryKind
import app.moneytracker.feature.operations.picker.CategoryAllPage
import app.moneytracker.feature.operations.picker.CategoryPickMode
import app.moneytracker.feature.operations.picker.PayeePickerPage
import app.moneytracker.feature.operations.picker.TagPickerPage
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Instant
import kotlin.uuid.Uuid

private enum class EntryPage { Main, Categories, Payee, Tags }

private val kindOptions = listOf("Расход", "Доход", "Перевод")

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun EntryRoute(navigator: Navigator, operationId: String?) {
    val viewModel = koinViewModel<EntryViewModel> { parametersOf(operationId?.let { OperationId(Uuid.parse(it)) }) }
    val state by viewModel.state.collectAsState()
    var page by rememberSaveable { mutableStateOf(EntryPage.Main) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        launch { viewModel.messages.collect { snackbar.showSnackbar(it) } }
        launch { viewModel.closed.collect { navigator.navigateBack() } }
    }

    BackHandler(enabled = page != EntryPage.Main) { page = EntryPage.Main }

    val ready = state as? EntryUiState.Ready
    when {
        page == EntryPage.Categories && ready != null -> CategoryAllPage(
            mode = when (ready.categoryMode) {
                CategoryMode.Income -> CategoryPickMode.Income
                CategoryMode.TransferOptional -> CategoryPickMode.TransferOptional
                else -> CategoryPickMode.Expense
            },
            selected = ready.selectedCategoryId,
            onPick = { id: CategoryId? ->
                viewModel.selectCategory(id)
                page = EntryPage.Main
            },
            onBack = { page = EntryPage.Main },
            onOpenCategories = { navigator.navigateTo(CategoriesRoute) },
        )
        page == EntryPage.Payee && ready != null -> PayeePickerPage(
            kind = if (ready.kind == EntryKind.Income) OperationKind.INCOME else OperationKind.EXPENSE,
            hasPayee = ready.hasPayee,
            onPick = {
                viewModel.applyPayee(it)
                page = EntryPage.Main
            },
            onClear = {
                viewModel.clearPayee()
                page = EntryPage.Main
            },
            onBack = { page = EntryPage.Main },
        )
        page == EntryPage.Tags && ready != null -> TagPickerPage(
            initial = ready.tagIds,
            onDone = {
                viewModel.setTags(it)
                page = EntryPage.Main
            },
            onBack = { page = EntryPage.Main },
        )
        else -> EntryMain(state, viewModel, snackbar, navigator, onOpenPage = { page = it })
    }
}

@Composable
private fun EntryMain(
    state: EntryUiState,
    viewModel: EntryViewModel,
    snackbar: SnackbarHostState,
    navigator: Navigator,
    onOpenPage: (EntryPage) -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when (state) {
            EntryUiState.Loading -> EntryHeader("Новая операция", onClose = navigator::navigateBack)
            EntryUiState.NotFound -> {
                EntryHeader("Изменить операцию", onClose = navigator::navigateBack)
                EntryMessage("Операция не найдена")
            }
            EntryUiState.Unsupported -> {
                EntryHeader("Изменить операцию", onClose = navigator::navigateBack, onDelete = { confirmDelete = true })
                EntryMessage("Долги пока нельзя редактировать — их можно только удалить")
            }
            is EntryUiState.Ready -> ReadyContent(
                state, viewModel, snackbar, navigator, onOpenPage, onDelete = { confirmDelete = true },
            )
        }
        if (state !is EntryUiState.Ready) SnackbarHost(snackbar)
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить операцию?") },
            text = { Text("Операция исчезнет из ленты и из бюджета.") },
            confirmButton = {
                MtButton("Удалить", onClick = {
                    confirmDelete = false
                    viewModel.delete()
                }, variant = ButtonVariant.Text)
            },
            dismissButton = { MtButton("Отмена", onClick = { confirmDelete = false }, variant = ButtonVariant.Text) },
        )
    }
}

@Composable
private fun EntryMessage(text: String) {
    Text(
        text,
        style = MoneyTrackerTheme.typography.bodyLarge,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(Spacing.space4),
    )
}

@Composable
private fun ColumnScope.ReadyContent(
    state: EntryUiState.Ready,
    viewModel: EntryViewModel,
    snackbar: SnackbarHostState,
    navigator: Navigator,
    onOpenPage: (EntryPage) -> Unit,
    onDelete: () -> Unit,
) {
    var datePicker by remember { mutableStateOf(false) }
    EntryHeader(
        title = state.title,
        onClose = navigator::navigateBack,
        onDelete = if (state.isEdit) onDelete else null,
        dateChip = state.dateChip,
        onDate = { datePicker = true },
    )
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        MtSegmentedButton(kindOptions, state.kindIndex, onSelect = { viewModel.setKind(EntryKind.entries[it]) })
        if (state.isFx) {
            EntryFxContent(state, viewModel)
        } else {
            AmountField(
                value = state.from.value,
                currency = state.from.currency,
                label = state.from.label,
                labelEnd = state.from.labelEnd,
                kind = state.from.kind,
            )
            if (state.kind == EntryKind.Transfer) {
                Text("Откуда", style = MoneyTrackerTheme.typography.labelMedium, color = MoneyTrackerTheme.colors.onSurfaceVariant)
                AccountChips(state.fromAccounts, viewModel::selectAccount)
                Text("Куда", style = MoneyTrackerTheme.typography.labelMedium, color = MoneyTrackerTheme.colors.onSurfaceVariant)
                AccountChips(state.toAccounts, viewModel::selectToAccount)
                Text(
                    "Счёт в другой валюте откроет две суммы и курс.",
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = MoneyTrackerTheme.colors.onSurfaceVariant,
                )
            } else {
                AccountChips(state.fromAccounts, viewModel::selectAccount)
            }
        }
        if (state.categoryMode != CategoryMode.None) {
            if (state.categoryMode == CategoryMode.TransferOptional) {
                Text(
                    "Категория расхода бюджета",
                    style = MoneyTrackerTheme.typography.labelMedium,
                    color = MoneyTrackerTheme.colors.onSurfaceVariant,
                )
            }
            CategoryPicker(
                items = state.categoryItems,
                selectedKey = state.selectedCategoryKey,
                onSelect = { viewModel.selectCategory(if (it.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(it.key))) },
                onShowAll = { onOpenPage(EntryPage.Categories) },
            )
        }
        FieldGroup {
            if (state.showPayee) {
                LinkField("storefront", state.payeeName, onClick = { onOpenPage(EntryPage.Payee) }, placeholder = "Получатель", hint = "из последних")
            }
            if (state.showTags) TagsField(state.tagLabels, onClick = { onOpenPage(EntryPage.Tags) })
            TextInputField("notes", state.comment, viewModel::setComment, placeholder = "Комментарий")
        }
    }
    SnackbarHost(snackbar)
    Column(
        Modifier.fillMaxWidth().clip(MtShapes.sheet).background(MoneyTrackerTheme.colors.surfaceContainerLow).padding(Spacing.space3),
    ) {
        Keypad(onKey = viewModel::onKey, onDone = viewModel::save, onClear = viewModel::clearAmount)
    }
    if (datePicker) DateDialog(state.date, onPick = viewModel::setDate, onDismiss = { datePicker = false })
}

@Composable
internal fun AccountChips(accounts: List<AccountChipUi>, onSelect: (app.moneytracker.core.model.account.AccountId) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        items(accounts, key = { it.id.value.toString() }) { account ->
            MtFilterChip(account.name, account.selected, onClick = { onSelect(account.id) }, leadingIcon = account.icon)
        }
    }
}

@Composable
private fun EntryHeader(
    title: String,
    onClose: () -> Unit,
    onDelete: (() -> Unit)? = null,
    dateChip: String? = null,
    onDate: () -> Unit = {},
) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        HeaderButton("close", "Закрыть", onClose)
        Text(title, style = MoneyTrackerTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
        if (onDelete != null) HeaderButton("delete", "Удалить операцию", onDelete)
        if (dateChip != null) {
            MtFilterChip(dateChip, selected = false, onClick = onDate, leadingIcon = "calendar_today")
            Box(Modifier.size(Spacing.space3))
        }
    }
}

@Composable
private fun HeaderButton(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { MtIcon(icon, contentDescription = description, tint = MoneyTrackerTheme.colors.onSurface) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            MtButton("Готово", onClick = {
                pickerState.selectedDateMillis?.let { onPick(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) }
                onDismiss()
            }, variant = ButtonVariant.Text)
        },
        dismissButton = { MtButton("Отмена", onClick = onDismiss, variant = ButtonVariant.Text) },
    ) { DatePicker(pickerState) }
}
