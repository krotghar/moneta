package app.moneytracker.feature.operations.entry

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.background
import app.moneytracker.core.designsystem.theme.Radius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryPicker
import app.moneytracker.core.designsystem.component.FieldGroup
import app.moneytracker.core.designsystem.component.Keypad
import app.moneytracker.core.designsystem.component.LinkField
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtExtendedFab
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.component.RuDatePickerDialog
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
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private enum class EntryPage { Main, Categories, Payee, Tags }

private val kindOptions = listOf("Расход", "Доход", "Перевод")

private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 340.dp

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

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page != EntryPage.Main,
        onBackCompleted = { page = EntryPage.Main },
    )

    val ready = state as? EntryUiState.Ready
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page == EntryPage.Main && ready != null && ready.keypadVisible && ready.isEdit,
        onBackCompleted = viewModel::closeKeypad,
    )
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
            onChange = viewModel::setTags,
            onBack = { page = EntryPage.Main },
        )
        else -> EntryMain(state, viewModel, snackbar, navigator, isEdit = operationId != null, onOpenPage = { page = it })
    }
}

@Composable
private fun EntryMain(
    state: EntryUiState,
    viewModel: EntryViewModel,
    snackbar: SnackbarHostState,
    navigator: Navigator,
    isEdit: Boolean,
    onOpenPage: (EntryPage) -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    Column(Modifier.fillMaxSize().background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when (state) {
            EntryUiState.Loading -> EntryHeader(if (isEdit) "Изменить операцию" else "Новая операция", onClose = navigator::navigateBack)
            EntryUiState.NotFound -> {
                EntryHeader("Изменить операцию", onClose = navigator::navigateBack)
                EntryMessage("Операция не найдена")
            }
            EntryUiState.Unsupported -> {
                EntryHeader("Изменить операцию", onClose = navigator::navigateBack)
                EntryMessage("Долги пока нельзя редактировать — их можно только удалить")
                Spacer(Modifier.weight(1f))
                EntryBottomRow(onDelete = viewModel::delete, onSave = null)
            }
            is EntryUiState.Ready -> ReadyContent(state, viewModel, snackbar, navigator, onOpenPage)
        }
        if (state !is EntryUiState.Ready) SnackbarHost(snackbar)
    }
}

@Composable
private fun DeleteOperationButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    MtButton(
        "Удалить операцию",
        onClick,
        modifier,
        variant = ButtonVariant.Text,
        icon = "delete",
        contentColor = MoneyTrackerTheme.colors.error,
    )
}

/** Without the keypad: «Удалить операцию» on the left, the FAB «Сохранить» on the right. */
@Composable
private fun EntryBottomRow(onDelete: (() -> Unit)?, onSave: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space4),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onDelete != null) {
            Box(Modifier.height(48.dp).offset(x = (-12).dp), contentAlignment = Alignment.CenterStart) {
                DeleteOperationButton(onDelete)
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (onSave != null) MtExtendedFab("Сохранить", onSave, icon = "check")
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
) {
    var datePicker by remember { mutableStateOf(false) }
    val header = @Composable {
        EntryHeader(
            title = state.title,
            onClose = navigator::navigateBack,
            dateChip = state.dateChip,
            onDate = { datePicker = true },
        )
    }
    // A phone on its side has no height for the form above the keypad: the keypad moves to the right. Decided by the
    // window, not by the space left here: the system keyboard of the comment field must not switch the layout.
    val window = LocalWindowInfo.current.containerSize
    val windowHeight = with(LocalDensity.current) { window.height.toDp() }
    val landscape = window.width > window.height && windowHeight < LANDSCAPE_MAX_HEIGHT
    // One layout for every state: the form stays at the same place of the composition, so a switch of the keypad
    // (the comment takes the focus) does not recreate it and its focus, scroll and sheets survive.
    Row(Modifier.fillMaxWidth().weight(1f)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            header()
            EntryForm(state, viewModel, onOpenPage, Modifier.weight(1f), showDelete = state.keypadVisible && state.isEdit)
            SnackbarHost(snackbar)
            if (!state.keypadVisible) {
                EntryBottomRow(onDelete = if (state.isEdit) viewModel::delete else null, onSave = viewModel::save)
            } else if (!landscape) {
                Column(
                    Modifier.fillMaxWidth().clip(MtShapes.sheet).background(MoneyTrackerTheme.colors.surfaceContainerLow).padding(Spacing.space3),
                ) {
                    Keypad(onKey = viewModel::onKey, onDone = viewModel::save, onClear = viewModel::clearAmount)
                }
            }
        }
        if (state.keypadVisible && landscape) {
            Box(
                Modifier
                    .width(LANDSCAPE_KEYPAD_WIDTH)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = Radius.xl, bottomStart = Radius.xl))
                    .background(MoneyTrackerTheme.colors.surfaceContainerLow)
                    .padding(Spacing.space3),
                contentAlignment = Alignment.Center,
            ) {
                Keypad(onKey = viewModel::onKey, onDone = viewModel::save, onClear = viewModel::clearAmount)
            }
        }
    }
    if (datePicker) RuDatePickerDialog(state.date, onPick = viewModel::setDate, onDismiss = { datePicker = false })
}

@Composable
private fun EntryForm(
    state: EntryUiState.Ready,
    viewModel: EntryViewModel,
    onOpenPage: (EntryPage) -> Unit,
    modifier: Modifier,
    showDelete: Boolean,
) {
    var currencySheet by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        MtSegmentedButton(kindOptions, state.kindIndex, onSelect = { viewModel.setKind(EntryKind.entries[it]) })
        if (state.isFx) {
            EntryFxContent(state, viewModel)
        } else {
            val foreign = state.foreign
            if (foreign != null) {
                EntryCurrencyContent(state, foreign, viewModel, onPickCurrency = { currencySheet = true })
            } else {
                AmountField(
                    value = state.from.value,
                    currency = state.from.currency,
                    label = state.from.label,
                    labelEnd = state.from.labelEnd,
                    kind = state.from.kind,
                    showCaret = state.keypadVisible,
                    modifier = Modifier.clickable {
                        focusManager.clearFocus()
                        viewModel.openKeypad()
                    },
                    currencyContent = state.currencyChip?.let { chip ->
                        { MtFilterChip(chip.label, selected = false, onClick = { currencySheet = true }, dropdown = true) }
                    },
                )
            }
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
                AccountChips(state.fromAccounts, viewModel::selectAccount, state.showMoreAccounts, viewModel::expandAccounts)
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
            if (state.refundNote != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                    MtIcon("undo", size = 16.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
                    Text(state.refundNote, style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.colors.onSurfaceVariant)
                }
            }
        }
        FieldGroup {
            if (state.showPayee) {
                LinkField("storefront", state.payeeName, onClick = { onOpenPage(EntryPage.Payee) }, placeholder = "Получатель", hint = "из последних")
            }
            if (state.showTags) TagsField(state.tagLabels, onClick = { onOpenPage(EntryPage.Tags) })
            TextInputField(
                "notes",
                state.comment,
                viewModel::setComment,
                modifier = Modifier.onFocusChanged { viewModel.onCommentFocus(it.hasFocus) },
                placeholder = "Комментарий",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )
        }
        if (showDelete) DeleteOperationButton(viewModel::delete, Modifier.offset(x = (-12).dp))
    }
    if (currencySheet) CurrencySheet(state.currencySheet, onPick = viewModel::selectCurrency, onDismiss = { currencySheet = false })
}

@Composable
internal fun AccountChips(
    accounts: List<AccountChipUi>,
    onSelect: (app.moneytracker.core.model.account.AccountId) -> Unit,
    showMore: Boolean = false,
    onMore: () -> Unit = {},
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        items(accounts, key = { it.id.value.toString() }) { account ->
            MtFilterChip(account.name, account.selected, onClick = { onSelect(account.id) }, leadingIcon = account.icon)
        }
        if (showMore) item(key = "more") { MtFilterChip("Ещё", selected = false, onClick = onMore, leadingIcon = "add") }
    }
}

@Composable
private fun EntryHeader(
    title: String,
    onClose: () -> Unit,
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
        Text(
            title,
            style = MoneyTrackerTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (dateChip != null) {
            MtFilterChip("\u00A0$dateChip\u00A0", selected = false, onClick = onDate, leadingIcon = "calendar_today", compact = true)
            Box(Modifier.size(Spacing.space2))
        }
    }
}

@Composable
private fun HeaderButton(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { MtIcon(icon, contentDescription = description, tint = MoneyTrackerTheme.colors.onSurface) }
}
