package app.moneta.feature.operations.entry

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.background
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.Radius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import app.moneta.core.designsystem.component.KeypadFocus
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtLeaveQuestion
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.keypadHardwareKeys
import app.moneta.core.designsystem.component.rememberKeypadFocus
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryPicker
import app.moneta.core.designsystem.component.FieldGroup
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.PlannedBadge
import app.moneta.core.designsystem.component.SwitchRow
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.TagsField
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.debt.DebtEntryScreen
import app.moneta.feature.operations.table.FormJournal
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.GoalRowUi
import app.moneta.feature.operations.picker.CategoryAllPage
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.PayeePickerPage
import app.moneta.feature.operations.picker.TagPickerPage
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private enum class EntryPage { Main, Categories, Payee, Tags }

private const val POST_TEXT = "Провести"

private val kindOptions = listOf("Расход", "Доход", "Перевод")

private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 340.dp

/** The entry form on a wide window — in the right column of the feed or on its own: wider fields only stretch apart. */
internal val DETAIL_MAX_WIDTH = 640.dp

@Composable
internal fun EntryRoute(
    navigator: Navigator,
    operationId: String?,
    startKind: EntryKind? = null,
    startAccount: AccountId? = null,
    startToAccount: AccountId? = null,
) {
    val target = remember(operationId, startKind, startAccount, startToAccount) {
        operationId?.let { EntryTarget.Edit(OperationId(Uuid.parse(it))) }
            ?: startKind?.let { EntryTarget.NewOfKind(it, startAccount, startToAccount) }
            ?: EntryTarget.New
    }
    EntryScreen(navigator, target)
}

/**
 * The entry screen: a new operation, an edit, or «Провести» of a recurring rule, by [target]. [onClose] — the screen is
 * the right column of the feed on a wide window (W3.1): closing, saving and deleting call it instead of going back.
 * [journal] — takes a save into the undo history of the wide window. [onSaved] comes before [onClose] once the operation
 * is written or deleted.
 */
@Composable
internal fun EntryScreen(
    navigator: Navigator,
    target: EntryTarget,
    onClose: (() -> Unit)? = null,
    journal: FormJournal? = null,
    onSaved: () -> Unit = {},
) {
    val viewModel = koinViewModel<EntryViewModel> { parametersOf(target, journal) }
    val state by viewModel.state.collectAsState()
    val close = onClose ?: navigator::navigateBack
    (state as? EntryUiState.Debt)?.let { debt ->
        DebtEntryScreen(navigator, debt.target, onClose, journal)
        return
    }
    val edited by viewModel.edited.collectAsState()
    LeaveEditor(edited, viewModel::discard, close.takeIf { onClose == null }, viewModel.saving)
    val done = rememberDone(close)
    var page by rememberSaveable { mutableStateOf(EntryPage.Main) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        launch { viewModel.messages.collect { snackbar.showSnackbar(it) } }
        launch {
            viewModel.closed.collect {
                onSaved()
                done()
            }
        }
        // The right column outlives other screens: the operation may have changed or gone while it was out of sight.
        if (onClose != null) viewModel.refreshIfChanged()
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
            noneTitle = ready.categoryItems.firstOrNull { it.key == EntryUiMapper.NO_CATEGORY_KEY }?.name ?: NO_CATEGORY_TITLE,
            onPick = { id: CategoryId? ->
                viewModel.selectCategory(id)
                page = EntryPage.Main
            },
            onBack = { page = EntryPage.Main },
            onOpenCategories = { navigator.navigateTo(CategoriesRoute) },
        )
        page == EntryPage.Payee && ready != null -> PayeePickerPage(
            kind = if (ready.kind == EntryKind.Income) OperationKind.INCOME else OperationKind.EXPENSE,
            categoryId = ready.selectedCategoryId,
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
        else -> EntryMain(state, viewModel, snackbar, target, close, onOpenPage = { page = it })
    }
}

@Composable
private fun EntryMain(
    state: EntryUiState,
    viewModel: EntryViewModel,
    snackbar: SnackbarHostState,
    target: EntryTarget,
    close: () -> Unit,
    onOpenPage: (EntryPage) -> Unit,
) {
    val isEdit = target is EntryTarget.Edit
    val isPost = target is EntryTarget.Post
    EntryFrame {
        when (state) {
            EntryUiState.Loading -> EntryHeader(
                when {
                    isPost -> "Провести"
                    isEdit -> "Изменить операцию"
                    else -> "Новая операция"
                },
                onClose = close,
            )
            EntryUiState.NotFound -> {
                val prefilled = target is EntryTarget.Prefilled
                EntryHeader(
                    when {
                        isPost -> "Провести"
                        prefilled -> "Новая операция"
                        else -> "Изменить операцию"
                    },
                    onClose = close,
                )
                EntryMessage(
                    when {
                        isPost -> "Регулярная операция не найдена"
                        prefilled -> "Счёт не найден"
                        else -> "Операция не найдена"
                    },
                )
            }
            is EntryUiState.Debt -> Unit
            is EntryUiState.Ready -> ReadyContent(state, viewModel, snackbar, close, onOpenPage)
        }
        if (state !is EntryUiState.Ready) SnackbarHost(snackbar)
    }
}

/**
 * The leave question of an editor on a wide window. [onBack] — the editor is a screen of its own: the system «back»
 * with something typed goes through it (and so asks) instead of popping the screen silently.
 */
@Composable
internal fun LeaveEditor(edited: Boolean, onDiscard: () -> Unit, onBack: (() -> Unit)?, saving: StateFlow<Boolean>) {
    MtLeaveQuestion(edited, writing = { saving.value }, onDiscard = onDiscard)
    val guard = LocalLeaveGuard.current
    // A failed write: the user stays with the error, the move that waited is dropped.
    LaunchedEffect(guard, saving) {
        var was = saving.value
        saving.collect { now ->
            if (was && !now) guard?.stay()
            was = now
        }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = guard != null && edited && onBack != null,
        onBackCompleted = { onBack?.invoke() },
    )
}

/** [close] after a save or a deletion: there is nothing left to ask about. */
@Composable
internal fun rememberDone(close: () -> Unit): () -> Unit {
    val guard by rememberUpdatedState(LocalLeaveGuard.current)
    val current by rememberUpdatedState(close)
    return remember { { guard?.written(current) ?: current() } }
}

/**
 * The row of the feed that opened the screen in the right column takes the focus when its click ends, after the screen
 * has asked for it (seen on the web): the keys would go to the row. Asked once more a few frames later.
 */
@Composable
internal fun RefocusAfterOpen(focus: KeypadFocus) {
    LaunchedEffect(focus) {
        repeat(REFOCUS_FRAMES) { withFrameNanos { } }
        focus.requestFocus()
    }
}

private const val REFOCUS_FRAMES = 2

/**
 * The frame of the entry screens: the surface under the system bars and, on a wide window, the form at most
 * [DETAIL_MAX_WIDTH] wide in the middle. The same layout on either width: crossing it keeps the form and its focus.
 */
@Composable
internal fun EntryFrame(content: @Composable ColumnScope.() -> Unit) {
    val width = if (isWideLayout()) Modifier.widthIn(max = DETAIL_MAX_WIDTH) else Modifier
    Box(
        Modifier.fillMaxSize().background(MonetaTheme.colors.surface).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(width.fillMaxWidth().fillMaxHeight(), content = content)
    }
}

@Composable
internal fun DeleteOperationButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    MtButton(
        "Удалить операцию",
        onClick,
        modifier,
        variant = ButtonVariant.Text,
        icon = "delete",
        contentColor = MonetaTheme.colors.error,
    )
}

/** Without the keypad: «Удалить операцию» on the left, the FAB «Сохранить» on the right. */
@Composable
internal fun EntryBottomRow(onDelete: (() -> Unit)?, onSave: (() -> Unit)?, saveText: String = "Сохранить") {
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
        if (onSave != null) MtExtendedFab(saveText, onSave, icon = "check")
    }
}

@Composable
internal fun EntryMessage(text: String) {
    Text(
        text,
        style = MonetaTheme.typography.bodyLarge,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(Spacing.space4),
    )
}

@Composable
private fun ColumnScope.ReadyContent(
    state: EntryUiState.Ready,
    viewModel: EntryViewModel,
    snackbar: SnackbarHostState,
    close: () -> Unit,
    onOpenPage: (EntryPage) -> Unit,
) {
    var datePicker by remember { mutableStateOf(false) }
    val header = @Composable {
        EntryHeader(
            title = state.title,
            onClose = close,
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
    // A wide window takes the amount from the keyboard too (decision 2a of W3.1); a digit opens the keypad, as a tap
    // on the amount does.
    val keysFocus = rememberKeypadFocus()
    RefocusAfterOpen(keysFocus)
    val keypadVisible = state.keypadVisible
    Row(
        Modifier.fillMaxWidth().weight(1f).keypadHardwareKeys(
            keysFocus,
            onKey = { key ->
                if (!keypadVisible) viewModel.openKeypad()
                viewModel.onKey(key)
            },
            onDone = viewModel::save,
            onClear = viewModel::clearAmount,
            onDismiss = close,
        ),
    ) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            header()
            EntryForm(state, viewModel, keysFocus, onOpenPage, Modifier.weight(1f), showDelete = state.keypadVisible && state.isEdit)
            SnackbarHost(snackbar)
            if (!state.keypadVisible) {
                EntryBottomRow(
                    onDelete = if (state.isEdit) viewModel::delete else null,
                    onSave = viewModel::save,
                    saveText = if (state.post != null) POST_TEXT else "Сохранить",
                )
            } else if (!landscape) {
                Column(
                    Modifier.fillMaxWidth().clip(MtShapes.sheet).background(MonetaTheme.colors.surfaceContainerLow).padding(Spacing.space3),
                ) {
                    Keypad(
                        onKey = viewModel::onKey,
                        onDone = viewModel::save,
                        onClear = viewModel::clearAmount,
                        doneContentDescription = if (state.post != null) POST_TEXT else "Сохранить",
                    )
                }
            }
        }
        if (state.keypadVisible && landscape) {
            Box(
                Modifier
                    .width(LANDSCAPE_KEYPAD_WIDTH)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = Radius.xl, bottomStart = Radius.xl))
                    .background(MonetaTheme.colors.surfaceContainerLow)
                    .padding(Spacing.space3),
                contentAlignment = Alignment.Center,
            ) {
                Keypad(
                        onKey = viewModel::onKey,
                        onDone = viewModel::save,
                        onClear = viewModel::clearAmount,
                        doneContentDescription = if (state.post != null) POST_TEXT else "Сохранить",
                    )
            }
        }
    }
    if (datePicker) RuDatePickerDialog(state.date, onPick = viewModel::setDate, onDismiss = { datePicker = false }, maxDate = state.lastDay)
}

@Composable
private fun EntryForm(
    state: EntryUiState.Ready,
    viewModel: EntryViewModel,
    keysFocus: KeypadFocus,
    onOpenPage: (EntryPage) -> Unit,
    modifier: Modifier,
    showDelete: Boolean,
) {
    var currencySheet by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // Asked in the key event of the field, the focus stays where it is (seen on the web): the keys get it a frame later.
    val leaveComment = {
        focusManager.clearFocus()
        scope.launch {
            withFrameNanos { }
            keysFocus.requestFocus()
        }
        Unit
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        val post = state.post
        if (post == null) {
            MtSegmentedButton(kindOptions, state.kindIndex, onSelect = { viewModel.setKind(EntryKind.entries[it]) })
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                PlannedBadge(post.badge)
                Text(post.planText, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
            }
        }
        if (state.isFx) {
            EntryFxContent(state, viewModel, keysFocus)
        } else {
            val foreign = state.foreign
            if (foreign != null) {
                EntryCurrencyContent(state, foreign, viewModel, keysFocus, onPickCurrency = { currencySheet = true })
            } else {
                AmountField(
                    value = state.from.value,
                    currency = state.from.currency,
                    label = state.from.label,
                    labelEnd = state.from.labelEnd,
                    labelEndNegative = state.from.labelEndNegative,
                    footer = state.from.envelope?.label,
                    footerEnd = state.from.envelope?.amount,
                    footerNegative = state.from.envelope?.negative == true,
                    kind = state.from.kind,
                    hint = state.from.hint,
                    showCaret = state.keypadVisible,
                    caret = state.from.caret,
                    onCaret = { position ->
                        focusManager.clearFocus()
                        keysFocus.requestFocus()
                        viewModel.placeCaret(AmountSlot.From, state.from.value, position)
                    },
                    modifier = Modifier.clickable {
                        focusManager.clearFocus()
                        keysFocus.requestFocus()
                        viewModel.openKeypad()
                    },
                    currencyContent = state.currencyChip?.let { chip ->
                        { MtFilterChip(chip.label, selected = false, onClick = { currencySheet = true }, dropdown = true) }
                    },
                )
            }
            if (state.kind == EntryKind.Transfer) {
                AccountRowLabel("Откуда", state.fromBalance)
                AccountChips(state.fromAccounts, viewModel::selectAccount)
                AccountRowLabel("Куда", state.toBalance)
                AccountChips(state.toAccounts, viewModel::selectToAccount)
                Text(
                    "Счёт в другой валюте откроет две суммы и курс.",
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            } else {
                AccountChips(state.fromAccounts, viewModel::selectAccount, state.showMoreAccounts, viewModel::expandAccounts)
            }
        }
        state.goalRow?.let { GoalRow(it, viewModel::selectGoal) }
        // Right under the amount: the form scrolls above the keypad, and the switch must not hide below the fold.
        if (state.post?.switchVisible == true) {
            SwitchRow(
                title = "Новая сумма для следующих",
                checked = state.post.switchOn,
                onCheckedChange = viewModel::setRememberAmount,
                subtitle = state.post.switchSubtitle,
            )
        }
        if (state.categoryMode != CategoryMode.None) {
            if (state.categoryMode == CategoryMode.TransferOptional) {
                Text(
                    "Из какого конверта",
                    style = MonetaTheme.typography.labelMedium,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
            CategoryPicker(
                items = state.categoryItems,
                selectedKey = state.selectedCategoryKey,
                onSelect = { viewModel.toggleCategory(if (it.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(it.key))) },
                onShowAll = { onOpenPage(EntryPage.Categories) },
            )
            if (state.refundNote != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                    MtIcon("undo", size = 16.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                    Text(state.refundNote, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
                }
            }
        }
        if (state.futureNote != null) FutureNote(state.futureNote)
        FieldGroup {
            if (state.showPayee) {
                LinkField("storefront", state.payeeName, onClick = { onOpenPage(EntryPage.Payee) }, placeholder = "Получатель", hint = "из последних")
            }
            if (state.showTags) TagsField(state.tagLabels, onClick = { onOpenPage(EntryPage.Tags) })
            TextInputField(
                "notes",
                state.comment,
                viewModel::setComment,
                modifier = Modifier
                    .onFocusChanged { viewModel.onCommentFocus(it.hasFocus) }
                    // Esc in the comment leaves the field, as a text field does elsewhere; the next one closes the screen.
                    .onPreviewKeyEvent { event ->
                        if (!keysFocus.enabled || event.key != Key.Escape) return@onPreviewKeyEvent false
                        // On the press: from the input of a web field the release does not arrive.
                        if (event.type == KeyEventType.KeyDown) leaveComment()
                        true
                    },
                placeholder = "Комментарий",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { leaveComment() }),
            )
        }
        state.recorded?.let { RecordedLine(it) }
        if (showDelete) DeleteOperationButton(viewModel::delete, Modifier.offset(x = (-12).dp))
    }
    if (currencySheet) CurrencySheet(state.currencySheet, onPick = viewModel::selectCurrency, onDismiss = { currencySheet = false })
}

@Composable
private fun GoalRow(row: GoalRowUi, onSelect: (SavingsGoalId?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        AccountRowLabel(row.label, balance = null)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            items(row.options, key = { it.goalId?.value?.toString() ?: "unassigned" }) { option ->
                MtFilterChip("${option.name} · ${option.caption}", option.selected, onClick = { onSelect(option.goalId) })
            }
        }
        row.note?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant) }
    }
}

@Composable
internal fun AccountChips(
    accounts: List<AccountChipUi>,
    onSelect: (app.moneta.core.model.account.AccountId) -> Unit,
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
internal fun EntryHeader(
    title: String,
    onClose: () -> Unit,
    dateChip: String? = null,
    onDate: () -> Unit = {},
) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        HeaderButton("close", "Закрыть", onClose)
        Text(
            title,
            style = MonetaTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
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
    ) { MtIcon(icon, contentDescription = description, tint = MonetaTheme.colors.onSurface) }
}

/** «Откуда» / «Куда» of a transfer with the balance of the chosen account at the right. */
@Composable
private fun AccountRowLabel(label: String, balance: BalanceUi?) {
    val style = MonetaTheme.typography.labelMedium
    val colors = MonetaTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (balance != null) {
            Text(
                withCurrencyGlyphs(balance.text),
                style = style,
                color = if (balance.negative) colors.error else colors.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Who recorded the operation and when; shared with the debt entry. */
@Composable
internal fun RecordedLine(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        MtIcon("person", size = 16.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        Text(text, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
    }
}

/** «Будущая дата: …» (7.6): the draft will wait for «Провести»; shared with the debt entry. */
@Composable
internal fun FutureNote(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        MtIcon(MtIcons.PLANNED, size = 16.dp, tint = MonetaTheme.extendedColors.planned)
        Text(text, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
    }
}
