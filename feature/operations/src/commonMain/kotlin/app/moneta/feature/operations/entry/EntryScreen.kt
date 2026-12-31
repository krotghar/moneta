package app.moneta.feature.operations.entry

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.rememberMtDone
import app.moneta.core.designsystem.component.MtLeaveEditor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.background
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.Radius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import app.moneta.core.designsystem.component.KeypadFocus
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.drawsKeypad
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.shortcutOf
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryPicker
import app.moneta.core.designsystem.component.FieldGroup
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.LocalAmountFieldColor
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.LocalFormLabels
import app.moneta.core.designsystem.component.MtFormLabels
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.PlannedBadge
import app.moneta.core.designsystem.component.SwitchRow
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.amountPaste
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
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private enum class EntryPage { Main, Categories, Payee, Tags }

private const val POST_TEXT = "Провести"

internal val kindOptions = listOf("Расход", "Доход", "Перевод")
internal const val DEBT_OPTION = "Долг"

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
 * is written or deleted. [onDebt] — the kinds have «Долг» too, and it is chosen.
 * Another [asked] brings the cursor back to the amount. [alsoEdited] — the debt has something typed, which goes with this
 * form; [onDropped] — both are dropped.
 */
@Composable
internal fun EntryScreen(
    navigator: Navigator,
    target: EntryTarget,
    onClose: (() -> Unit)? = null,
    journal: FormJournal? = null,
    onSaved: () -> Unit = {},
    asked: Int = 0,
    alsoEdited: Boolean = false,
    onDropped: () -> Unit = {},
    onDebt: (() -> Unit)? = null,
) {
    val viewModel = koinViewModel<EntryViewModel> { parametersOf(target, journal) }
    val state by viewModel.state.collectAsState()
    val close = onClose ?: navigator::navigateBack
    (state as? EntryUiState.Debt)?.let { debt ->
        DebtEntryScreen(navigator, debt.target, onClose, journal)
        return
    }
    val edited by viewModel.edited.collectAsState()
    val drop = {
        viewModel.discard()
        onDropped()
    }
    MtLeaveEditor(edited || alsoEdited, drop, close.takeIf { onClose == null }, viewModel.saving)
    val done = rememberMtDone(close)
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
    val drawn = drawsKeypad()
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page == EntryPage.Main && ready != null && ready.keypadVisible && ready.isEdit && drawn,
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
        else -> EntryMain(
            state, viewModel, snackbar, target, close,
            onOpenPage = { page = it },
            asked, onDebt,
            inColumn = onClose != null && !drawn,
            onNewCategory = { navigator.navigateTo(CategoriesRoute) },
            undoKept = { (edited || alsoEdited) && !viewModel.saving.value },
        )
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
    asked: Int,
    onDebt: (() -> Unit)?,
    inColumn: Boolean,
    onNewCategory: () -> Unit,
    undoKept: () -> Boolean,
) {
    val isEdit = target is EntryTarget.Edit
    val isPost = target is EntryTarget.Post
    EntryFrame(inColumn, Modifier.keepsUndo(undoKept)) {
        when (state) {
            EntryUiState.Loading -> ColumnHeader(
                inColumn,
                when {
                    isPost -> "Провести"
                    isEdit -> "Изменить операцию"
                    else -> "Новая операция"
                },
                onClose = close,
            )
            EntryUiState.NotFound -> {
                val prefilled = target is EntryTarget.Prefilled
                ColumnHeader(
                inColumn,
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
            is EntryUiState.Ready -> ReadyContent(state, viewModel, snackbar, close, onOpenPage, asked, onDebt, inColumn, onNewCategory)
        }
        if (state !is EntryUiState.Ready) SnackbarHost(snackbar)
    }
}

/**
 * The row of the feed that opened the screen in the right column takes the focus when its click ends, after the screen
 * has asked for it (seen on the web): the keys would go to the row. Asked once more a few frames later.
 */
@Composable
internal fun RefocusAfterOpen(focus: KeypadFocus, asked: Int = 0) {
    LaunchedEffect(focus, asked) {
        repeat(REFOCUS_FRAMES) { withFrameNanos { } }
        focus.requestFocus()
    }
}

private const val REFOCUS_FRAMES = 2

/**
 * The frame of the entry screens: the surface under the system bars and, on a wide window, the form at most
 * [DETAIL_MAX_WIDTH] wide in the middle. The same layout on either width: crossing it keeps the form and its focus.
 */
/**
 * Ctrl/Cmd+Z over a form with something typed goes no further: the history would take back an edit made before it. While
 * the form is being written the key is for that write.
 */
internal fun Modifier.keepsUndo(typed: () -> Boolean): Modifier =
    onKeyEvent { shortcutOf(it) == MtShortcut(Key.Z, command = true) && typed() }

@Composable
internal fun EntryFrame(column: Boolean = false, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val width = if (isWideLayout()) Modifier.widthIn(max = DETAIL_MAX_WIDTH) else Modifier
    val surface = MonetaTheme.colors.surface
    Box(
        // The right column keeps the fill of its card, as the other cards do.
        modifier.fillMaxSize().then(if (column) Modifier else Modifier.background(surface)).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        CompositionLocalProvider(LocalAmountFieldColor provides if (column) surface else Color.Unspecified) {
            Column(width.fillMaxWidth().fillMaxHeight(), content = content)
        }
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

/** In place of the keypad where it is not drawn: as at the bottom of the other forms of a wide window. */
@Composable
internal fun EntryActions(saveText: String, keysFocus: KeypadFocus, onSave: () -> Unit, onClose: () -> Unit) {
    // Not saved or not left: the keys are for the amount again.
    fun thenKeys(action: () -> Unit): () -> Unit = {
        action()
        keysFocus.requestFocus()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(MonetaTheme.colors.outlineVariant))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WideButton("Отмена", thenKeys(onClose), style = WideButtonStyle.Text, keyHint = "Esc")
        WideButton(saveText, thenKeys(onSave), keyHint = "Enter")
    }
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
    asked: Int,
    onDebt: (() -> Unit)?,
    inColumn: Boolean,
    onNewCategory: () -> Unit,
) {
    var datePicker by remember { mutableStateOf(false) }
    val header = @Composable {
        ColumnHeader(
            inColumn,
            title = state.title,
            onClose = close,
            // Where the keypad is not drawn, the date is a field of the form.
            dateChip = state.dateChip.takeIf { drawsKeypad() },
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
    // A wide window takes the amount from the keyboard (decision 2a of W3.1); a digit brings the cursor to the amount,
    // as a tap on it does.
    val keysFocus = rememberKeypadFocus()
    RefocusAfterOpen(keysFocus, asked)
    val keypadVisible = state.keypadVisible
    val drawn = drawsKeypad()
    LaunchedEffect(viewModel, drawn) { if (!drawn) viewModel.openKeypad() }
    val saveText = if (state.post != null) POST_TEXT else "Сохранить"
    Row(
        Modifier.fillMaxWidth().weight(1f).amountPaste(viewModel::paste).keypadHardwareKeys(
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
            EntryForm(state, viewModel, keysFocus, onOpenPage, { datePicker = true }, Modifier.weight(1f), showDelete = (state.keypadVisible || !drawn) && state.isEdit, onDebt, inColumn, onNewCategory)
            SnackbarHost(snackbar)
            if (!drawn) {
                EntryActions(saveText, keysFocus, viewModel::save, close)
            } else if (!state.keypadVisible) {
                EntryBottomRow(
                    onDelete = if (state.isEdit) viewModel::delete else null,
                    onSave = viewModel::save,
                    saveText = saveText,
                )
            } else if (!landscape) {
                Column(
                    Modifier.fillMaxWidth().clip(MtShapes.sheet).background(MonetaTheme.colors.surfaceContainerLow).padding(Spacing.space3),
                ) {
                    Keypad(
                        onKey = viewModel::onKey,
                        onDone = viewModel::save,
                        onClear = viewModel::clearAmount,
                        doneContentDescription = saveText,
                    )
                }
            }
        }
        if (state.keypadVisible && landscape && drawn) {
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
                        doneContentDescription = saveText,
                    )
            }
        }
    }
    if (datePicker) RuDatePickerDialog(
            state.date,
            onPick = viewModel::setDate,
            onDismiss = {
                datePicker = false
                keysFocus.requestFocus()
            },
            maxDate = state.lastDay,
        )
}

@Composable
private fun EntryForm(
    state: EntryUiState.Ready,
    viewModel: EntryViewModel,
    keysFocus: KeypadFocus,
    onOpenPage: (EntryPage) -> Unit,
    onDate: () -> Unit,
    modifier: Modifier,
    showDelete: Boolean,
    onDebt: (() -> Unit)?,
    inColumn: Boolean,
    onNewCategory: () -> Unit,
) {
    var currencySheet by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val drawn = drawsKeypad()

    /** A click leaves the focus on what was clicked: the next Enter is to save, not to press it again. */
    fun <T> thenKeys(action: (T) -> Unit): (T) -> Unit = { value ->
        action(value)
        keysFocus.requestFocus()
    }
    // Asked in the key event of the field, the focus stays where it is (seen on the web): the keys get it a frame later.
    val leaveComment = {
        focusManager.clearFocus()
        scope.launch {
            withFrameNanos { }
            keysFocus.requestFocus()
            if (!drawn) viewModel.openKeypad()
        }
        Unit
    }
    // A browser hands the last character over a frame after its key.
    val saveFromComment = {
        scope.launch {
            withFrameNanos { }
            viewModel.save()
        }
        Unit
    }
    CompositionLocalProvider(LocalFormLabels provides if (drawn) MtFormLabels.Above else MtFormLabels.Start) {
        Column(
            modifier.verticalScroll(rememberScrollState())
                .padding(start = Spacing.space4, end = Spacing.space4, top = if (inColumn) Spacing.space1 else 0.dp, bottom = Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            val post = state.post
            if (post == null && onDebt != null) {
                KindsWithDebt(state.kindIndex) { index ->
                    if (index == kindOptions.size) {
                        onDebt()
                    } else {
                        viewModel.setKind(EntryKind.entries[index])
                        keysFocus.requestFocus()
                    }
                }
            } else if (post == null) {
                MtSegmentedButton(kindOptions, state.kindIndex, onSelect = thenKeys { viewModel.setKind(EntryKind.entries[it]) })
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
                if (!drawn) {
                    EntryWideAccounts(state, viewModel, keysFocus)
                } else if (state.kind == EntryKind.Transfer) {
                    AccountRowLabel("Откуда", state.fromBalance)
                    AccountChips(state.fromAccounts, thenKeys(viewModel::selectAccount))
                    AccountRowLabel("Куда", state.toBalance)
                    AccountChips(state.toAccounts, thenKeys(viewModel::selectToAccount))
                } else {
                    AccountChips(state.fromAccounts, thenKeys(viewModel::selectAccount), state.showMoreAccounts) {
                        viewModel.expandAccounts()
                        keysFocus.requestFocus()
                    }
                }
            }
            state.goalRow?.let { if (drawn) GoalRow(it, thenKeys(viewModel::selectGoal)) else EntryWideGoal(it, thenKeys(viewModel::selectGoal)) }
            // Right under the amount: the form scrolls above the keypad, and the switch must not hide below the fold.
            if (state.post?.switchVisible == true) {
                SwitchRow(
                    title = "Новая сумма для следующих",
                    checked = state.post.switchOn,
                    onCheckedChange = thenKeys(viewModel::setRememberAmount),
                    subtitle = state.post.switchSubtitle,
                )
            }
            val comment = Modifier
                .onFocusChanged { viewModel.onCommentFocus(it.hasFocus) }
                // Esc in the comment leaves the field, as a text field does elsewhere; the next one closes the screen.
                .onPreviewKeyEvent { event ->
                    // Where the field has no «Готово» of a keyboard, Enter is read here.
                    val enter = !drawn && (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    if (enter) {
                        if (event.type == KeyEventType.KeyDown) saveFromComment()
                        return@onPreviewKeyEvent true
                    }
                    if (!keysFocus.enabled || event.key != Key.Escape) return@onPreviewKeyEvent false
                    // On the press: from the input of a web field the release does not arrive.
                    if (event.type == KeyEventType.KeyDown) leaveComment()
                    true
                }
            if (!drawn) {
                EntryWideDetails(state, viewModel, keysFocus, comment, onPayee = { onOpenPage(EntryPage.Payee) }, onTags = { onOpenPage(EntryPage.Tags) }, onDate, onNewCategory)
            }
            if (drawn && state.categoryMode != CategoryMode.None) {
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
                    onSelect = thenKeys { viewModel.toggleCategory(if (it.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(it.key))) },
                    onShowAll = { onOpenPage(EntryPage.Categories) },
                )
                if (state.refundNote != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                        MtIcon("undo", size = 16.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                        Text(state.refundNote, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
                    }
                }
            }
            if (drawn && state.futureNote != null) FutureNote(state.futureNote)
            if (drawn) FieldGroup {
                if (state.showPayee) {
                    LinkField("storefront", state.payeeName, onClick = { onOpenPage(EntryPage.Payee) }, placeholder = "Получатель", hint = "из последних")
                }
                if (state.showTags) TagsField(state.tagLabels, onClick = { onOpenPage(EntryPage.Tags) })
                TextInputField(
                    "notes",
                    state.comment,
                    viewModel::setComment,
                    keepsTyped = true,
                    modifier = comment,
                    placeholder = "Комментарий",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { leaveComment() }),
                )
            }
            state.recorded?.let { RecordedLine(it) }
            if (showDelete) DeleteOperationButton(viewModel::delete, Modifier.offset(x = (-12).dp))
        }
    }
    val thenClose = {
        currencySheet = false
        keysFocus.requestFocus()
    }
    if (currencySheet) CurrencySheet(state.currencySheet, onPick = viewModel::selectCurrency, onDismiss = thenClose)
}

/** The kinds of a new operation in the card of a wide window. */
@Composable
internal fun KindsWithDebt(selected: Int, onSelect: (Int) -> Unit) {
    // Without the check mark four words fit the narrowest card.
    MtSegmentedButton(kindOptions + DEBT_OPTION, selected, onSelect, showCheck = false)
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
internal fun ColumnHeader(
    inColumn: Boolean,
    title: String,
    onClose: () -> Unit,
    dateChip: String? = null,
    onDate: () -> Unit = {},
) {
    // In the right column — the header of its cards.
    if (inColumn) MtCardHeader(title, onClose) else EntryHeader(title, onClose, dateChip, onDate)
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
        HeaderTitle(title, Modifier.weight(1f))
        if (dateChip != null) {
            MtFilterChip("\u00A0$dateChip\u00A0", selected = false, onClick = onDate, leadingIcon = "calendar_today", compact = true)
            Box(Modifier.size(Spacing.space2))
        }
    }
}

/** Beside «Сегодня» a long title gives up its size before its letters. */
@Composable
private fun HeaderTitle(title: String, modifier: Modifier) {
    val style = MonetaTheme.roles.nav.copy(color = MonetaTheme.colors.onSurface)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val whole = measurer.measure(title, style, softWrap = false, maxLines = 1).size.width
        val fitted = if (whole <= constraints.maxWidth) 1f else constraints.maxWidth / whole.toFloat() * 0.98f
        val size = maxOf(style.fontSize.value * fitted, MIN_TITLE_SIZE).sp
        Text(title, style = style.copy(fontSize = size), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

private const val MIN_TITLE_SIZE = 18f

@Composable
private fun HeaderButton(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClick),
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
