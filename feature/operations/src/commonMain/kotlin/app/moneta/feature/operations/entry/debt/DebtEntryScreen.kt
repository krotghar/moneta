package app.moneta.feature.operations.entry.debt

import androidx.compose.foundation.layout.offset
import app.moneta.core.designsystem.component.rememberMtDone
import app.moneta.core.designsystem.component.MtLeaveEditor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import org.koin.compose.koinInject
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.core.designsystem.component.MtOrdinaryKeys
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtShortcut
import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtFieldEscape
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryPicker
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.PlannedBadge
import app.moneta.core.designsystem.component.SwitchRow
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.AccountChips
import app.moneta.feature.operations.entry.DeleteOperationButton
import app.moneta.feature.operations.entry.EntryActions
import app.moneta.feature.operations.entry.EntryBottomRow
import app.moneta.feature.operations.entry.EntryHeader
import app.moneta.feature.operations.entry.EntryFrame
import app.moneta.feature.operations.entry.RefocusAfterOpen
import app.moneta.core.designsystem.component.drawsKeypad
import app.moneta.core.designsystem.component.keypadHardwareKeys
import app.moneta.core.designsystem.component.rememberKeypadFocus
import app.moneta.feature.operations.entry.EntryMessage
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.FutureNote
import app.moneta.feature.operations.entry.RecordedLine
import app.moneta.feature.operations.picker.CategoryAllPage
import app.moneta.feature.operations.picker.CategoryPickMode
import kotlinx.coroutines.launch
import app.moneta.feature.operations.table.FormJournal
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private enum class DebtPage { Main, Categories }

private const val ALL_LABEL = "Все…"

private const val POST_TEXT = "Провести"

/** The route of a new debt operation: [payeeId] is a UUID string, [kind] a [DebtEntryKind] name. */
@Composable
internal fun DebtEntryHost(navigator: Navigator, payeeId: String?, kind: String?) {
    val target = remember(payeeId, kind) {
        DebtEntryTarget.New(
            payeeId?.let { PayeeId(Uuid.parse(it)) },
            kind?.let { name -> DebtEntryKind.entries.firstOrNull { it.name == name } },
        )
    }
    // A wide window shows the undo history: the save gets its step, and Ctrl/Cmd+Z pressed right after it waits.
    val edits = if (isWideLayout()) koinInject<OperationEdits>() else null
    if (edits != null) MtShortcuts { it == MtShortcut(Key.Z, command = true) && edits.undoAfterWrites() }
    DebtEntryScreen(navigator, target, journal = edits?.forms)
}

/**
 * The debt screen: «Дал / Взял / Вернули», a person, an amount, an account and, for a given debt, the envelope.
 * [onClose] — as in `EntryScreen`: the screen is the right column of the feed.
 */
@Composable
internal fun DebtEntryScreen(navigator: Navigator, target: DebtEntryTarget, onClose: (() -> Unit)? = null, journal: FormJournal? = null) {
    val viewModel = koinViewModel<DebtEntryViewModel> { parametersOf(target, journal) }
    val close = onClose ?: navigator::navigateBack
    val state by viewModel.state.collectAsState()
    val edited by viewModel.edited.collectAsState()
    MtLeaveEditor(edited, viewModel::discard, close.takeIf { onClose == null }, viewModel.saving)
    val done = rememberMtDone(close)
    var page by rememberSaveable { mutableStateOf(DebtPage.Main) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        launch { viewModel.messages.collect { snackbar.showSnackbar(it) } }
        launch { viewModel.closed.collect { done() } }
        // The right column outlives other screens: the operation may have changed or gone while it was out of sight.
        if (onClose != null) viewModel.refreshIfChanged()
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page != DebtPage.Main,
        onBackCompleted = { page = DebtPage.Main },
    )
    val ready = state as? DebtEntryUiState.Ready
    val drawn = drawsKeypad()
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = page == DebtPage.Main && ready != null && ready.keypadVisible && ready.isEdit && drawn,
        onBackCompleted = viewModel::closeKeypad,
    )
    if (page == DebtPage.Categories && ready != null) {
        CategoryAllPage(
            mode = CategoryPickMode.TransferOptional,
            selected = ready.envelope?.selectedId,
            onPick = { id: CategoryId? ->
                viewModel.selectCategory(id)
                page = DebtPage.Main
            },
            onBack = { page = DebtPage.Main },
            onOpenCategories = { navigator.navigateTo(CategoriesRoute) },
        )
        return
    }
    EntryFrame {
        when (val current = state) {
            DebtEntryUiState.Loading -> EntryHeader("Долг", onClose = close)
            DebtEntryUiState.NotFound -> {
                EntryHeader("Долг", onClose = close)
                EntryMessage("Операция не найдена")
            }
            is DebtEntryUiState.Ready -> DebtEntryContent(current, viewModel, snackbar, close, onAllCategories = { page = DebtPage.Categories })
        }
        if (state !is DebtEntryUiState.Ready) SnackbarHost(snackbar)
    }
}

@Composable
private fun ColumnScope.DebtEntryContent(
    state: DebtEntryUiState.Ready,
    viewModel: DebtEntryViewModel,
    snackbar: SnackbarHostState,
    close: () -> Unit,
    onAllCategories: () -> Unit,
) {
    var datePicker by remember { mutableStateOf(false) }
    var personDialog by remember { mutableStateOf(false) }
    // The keyboard of a wide window, as on the entry screen: digits go to the amount, Enter saves, Esc closes.
    val keysFocus = rememberKeypadFocus()
    RefocusAfterOpen(keysFocus)
    val keypadVisible = state.keypadVisible
    val drawn = drawsKeypad()
    LaunchedEffect(viewModel, drawn) { if (!drawn) viewModel.openKeypad() }
    val saveText = if (state.post != null) POST_TEXT else "Сохранить"

    /** As in the entry form: the next Enter is to save, not to press what was clicked again. */
    fun <T> thenKeys(action: (T) -> Unit): (T) -> Unit = { value ->
        action(value)
        keysFocus.requestFocus()
    }
    EntryHeader(if (state.post != null) POST_TEXT else "Долг", onClose = close, dateChip = state.dateChip, onDate = { datePicker = true })
    // The buttons at the bottom too: a digit after a click on one of them is for the amount.
    Column(
        Modifier
            .weight(1f)
            .keypadHardwareKeys(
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
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            val post = state.post
            if (post == null) {
                MtSegmentedButton(state.segments, state.segmentIndex, onSelect = thenKeys(viewModel::setSegment))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                    PlannedBadge("Долг")
                    Text(post.planText, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                items(state.people, key = { it.id.value.toString() }) { person ->
                    MtFilterChip(person.name, person.selected, onClick = { thenKeys(viewModel::selectPerson)(person.id) }, leadingIcon = "person")
                }
                if (state.post == null) {
                    item(key = "new") {
                        MtFilterChip(state.newPerson ?: "Новый", state.newPerson != null, onClick = { personDialog = true }, leadingIcon = "person_add")
                    }
                }
            }
            AmountField(
                value = state.amount.value,
                currency = state.amount.currency,
                label = state.amount.label,
                labelEnd = state.amount.labelEnd,
                kind = state.amount.kind,
                showCaret = state.keypadVisible,
                caret = state.amount.caret,
                onCaret = { position ->
                    keysFocus.requestFocus()
                    viewModel.placeCaret(state.amount.value, position)
                },
                modifier = Modifier.clickable {
                    keysFocus.requestFocus()
                    viewModel.openKeypad()
                },
            )
            if (state.hint != null) {
                Text(state.hint, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
            }
            state.otherCurrencyNote?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant) }
            if (state.post?.switchVisible == true) {
                SwitchRow(
                    title = "Новая сумма для следующих",
                    checked = state.post.switchOn,
                    onCheckedChange = thenKeys(viewModel::setRememberAmount),
                    subtitle = state.post.switchSubtitle,
                )
            }
            AccountChips(state.accounts, thenKeys(viewModel::selectAccount), state.showMoreAccounts) {
                viewModel.expandAccounts()
                keysFocus.requestFocus()
            }
            state.envelope?.let { envelope ->
                Text("Из какого конверта", style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
                CategoryPicker(
                    items = envelope.items,
                    selectedKey = envelope.selectedKey,
                    onSelect = thenKeys { viewModel.selectCategory(if (it.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(it.key))) },
                    onShowAll = onAllCategories,
                    allLabel = ALL_LABEL,
                )
            }
            state.freeNote?.let { note ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                    MtIcon("input", size = 16.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                    Text(note, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
                }
            }
            state.futureNote?.let { FutureNote(it) }
            state.recorded?.let { RecordedLine(it) }
            if (!drawn && state.isEdit) DeleteOperationButton(viewModel::delete, Modifier.offset(x = (-12).dp))
        }
        SnackbarHost(snackbar)
        if (!drawn) {
            EntryActions(saveText, keysFocus, viewModel::save, close)
        } else if (!state.keypadVisible) {
            EntryBottomRow(
                onDelete = if (state.isEdit) viewModel::delete else null,
                onSave = viewModel::save,
                saveText = saveText,
            )
        } else {
            Column(Modifier.fillMaxWidth().clip(MtShapes.sheet).background(MonetaTheme.colors.surfaceContainerLow).padding(Spacing.space3)) {
                Keypad(
                    onKey = viewModel::onKey,
                    onDone = viewModel::save,
                    onClear = viewModel::clearAmount,
                    doneContentDescription = saveText,
                )
            }
        }
    }
    if (datePicker) RuDatePickerDialog(state.date, onPick = viewModel::setDate, onDismiss = { datePicker = false; keysFocus.requestFocus() }, maxDate = state.lastDay)
    if (personDialog) {
        NewPersonDialog(
            onConfirm = {
                viewModel.addPerson(it)
                personDialog = false
                keysFocus.requestFocus()
            },
            onDismiss = { personDialog = false; keysFocus.requestFocus() },
        )
    }
}

@Composable
private fun NewPersonDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    MtOrdinaryKeys()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый человек") },
        text = { MtFieldEscape { escape -> TextInputField("person", name, { name = it }, escape, placeholder = "Имя") } },
        confirmButton = { MtButton("Добавить", { onConfirm(name) }, variant = ButtonVariant.Text, enabled = name.isNotBlank()) },
        dismissButton = { MtButton("Отмена", onDismiss, variant = ButtonVariant.Text) },
    )
}
