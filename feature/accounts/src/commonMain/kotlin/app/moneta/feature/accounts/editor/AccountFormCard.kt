package app.moneta.feature.accounts.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtOrdinaryKeys
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.mtLayerOpening
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.feature.accounts.card.AccountCardUiState
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.logic.AccountFormError
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun NewAccountCard(type: AccountType?, onClose: () -> Unit, onCreated: (accountId: String) -> Unit) {
    val viewModel = koinViewModel<AccountEditorViewModel>()
    val state by viewModel.state.collectAsState()
    val ready = state as? AccountEditorUiState.Ready ?: return
    val snackbar = remember { SnackbarHostState() }
    val formState = rememberMtFormState()
    LaunchedEffect(viewModel) { viewModel.messages.collect { if (!saidUnderAField(it)) launch { snackbar.showSnackbar(it) } } }
    LaunchedEffect(viewModel) {
        viewModel.saveResults.collect { result ->
            when (result) {
                is SaveResult.Saved -> formState.saved { onCreated(result.id.value.toString()) }
                is SaveResult.Failed -> formState.failed(result.field)
            }
        }
    }
    HoldUndo { viewModel.writing }
    // The type chosen in «Добавить» is the blank form itself, not something typed into it.
    val initial = if (type == null) ready.initial else ready.initial.copy(type = type)
    Box(Modifier.fillMaxSize()) {
        MtCardForm(
            title = "Новый счёт",
            dirty = viewModel.draft.dirty(initial),
            onSave = { viewModel.saveInCard(viewModel.draft.value(initial)) },
            onClose = {
                viewModel.draft.clear()
                onClose()
            },
            state = formState,
        ) {
            AccountFormFields(viewModel.draft, initial, ready.today, formState)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 60.dp))
    }
}

@Composable
internal fun EditAccountCard(accountId: String, onClose: () -> Unit, onSaved: () -> Unit, onGone: () -> Unit) {
    val id = remember(accountId) { AccountId(Uuid.parse(accountId)) }
    val viewModel = koinViewModel<AccountCardViewModel> { parametersOf(id) }
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val formState = rememberMtFormState()
    var deleteOpen by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { if (!saidUnderAField(it)) launch { snackbar.showSnackbar(it) } } }
    LaunchedEffect(viewModel) {
        viewModel.saveResults.collect { result ->
            when (result) {
                is SaveResult.Saved -> formState.saved(onSaved)
                is SaveResult.Failed -> formState.failed(result.field)
            }
        }
    }
    LaunchedEffect(viewModel) { viewModel.closed.collect { onGone() } }
    HoldUndo { viewModel.writing }
    if (state is AccountCardUiState.NotFound) LaunchedEffect(Unit) { onGone() }
    val content = state as? AccountCardUiState.Content ?: return
    val initial = content.form
    Box(Modifier.fillMaxSize()) {
        MtCardForm(
            title = "Изменить счёт",
            dirty = viewModel.draft.dirty(initial),
            onSave = { viewModel.saveInCard(viewModel.draft.value(initial)) },
            onClose = {
                viewModel.draft.clear()
                onClose()
            },
            state = formState,
        ) {
            AccountFormFields(viewModel.draft, initial, content.today, formState, content.hasOperations)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val archived = content.account.archived
                MtButton(
                    if (archived) "Вернуть счёт" else "Скрыть счёт",
                    { viewModel.setArchivedInCard(!archived) },
                    variant = ButtonVariant.Text,
                    icon = if (archived) "visibility" else "visibility_off",
                )
                MtButton("Удалить счёт", { mtLayerOpening(); deleteOpen = true }, variant = ButtonVariant.Text, contentColor = MonetaTheme.colors.error)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 60.dp))
    }
    if (deleteOpen) {
        DeleteAccountDialog(initial.name, onConfirm = viewModel::delete, onDismiss = { deleteOpen = false })
    }
}

/** The field says it itself, and a message over the form would cover it. */
private fun saidUnderAField(text: String): Boolean =
    text == UNREAD_DATE || AccountFormError.entries.any { it.field != null && it.text == text }

/** While a form writes, Ctrl/Cmd+Z is its own: the step of this edit is not recorded yet and the one before would go. */
@Composable
internal fun HoldUndo(writing: () -> Boolean) {
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && writing() }
}

@Composable
internal fun DeleteAccountDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    MtOrdinaryKeys()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Удалить счёт?") },
        text = { Text("Счёт «$name» исчезнет из списка. Если на него ссылаются операции, удалить его нельзя — тогда его можно скрыть.") },
        confirmButton = {
            MtButton("Удалить", { onDismiss(); onConfirm() }, variant = ButtonVariant.Text, contentColor = MonetaTheme.colors.error)
        },
        dismissButton = { MtButton("Отмена", onDismiss, variant = ButtonVariant.Text) },
    )
}
