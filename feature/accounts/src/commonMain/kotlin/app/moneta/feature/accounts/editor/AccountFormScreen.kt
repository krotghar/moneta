package app.moneta.feature.accounts.editor

import app.moneta.core.designsystem.component.rememberMtDone
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.rememberMtFormState
import kotlinx.coroutines.launch
import app.moneta.core.model.account.AccountId
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.ui.DETAIL_CONTENT_MAX_WIDTH
import org.koin.compose.viewmodel.koinViewModel

/**
 * Creating an account (`AccountEditorRoute()` without an id). As a screen of its own [onClose] and [onCreated] are `null`:
 * the header has «Назад» and closing goes back. In the detail column of a wide window [onClose] cancels, [onCreated]
 * gets the id of the new account, and there is no «Назад».
 */
@Composable
fun AccountFormScreen(
    navigator: Navigator,
    onClose: (() -> Unit)? = null,
    onCreated: ((AccountId) -> Unit)? = null,
) {
    val viewModel = koinViewModel<AccountEditorViewModel>()
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val formState = rememberMtFormState()
    LaunchedEffect(viewModel) { viewModel.messages.collect { launch { snackbar.showSnackbar(it) } } }
    val done = rememberMtDone(navigator::navigateBack)
    LaunchedEffect(viewModel) {
        viewModel.saveResults.collect { result ->
            when (result) {
                is SaveResult.Saved -> formState.saved { onCreated?.invoke(result.id) ?: done() }
                is SaveResult.Failed -> formState.failed(result.field)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        when (val current = state) {
            AccountEditorUiState.Loading -> Unit
            is AccountEditorUiState.Ready -> AccountFormContent(
                title = "Новый счёт",
                initial = current.initial,
                today = current.today,
                onSave = viewModel::save,
                onBack = {
                    // Going back asks about what was typed, so it is dropped by the answer.
                    if (onClose == null) {
                        navigator.navigateBack()
                    } else {
                        viewModel.draft.clear()
                        onClose()
                    }
                },
                draft = viewModel.draft,
                formState = formState,
                inPane = onClose != null,
                contentMaxWidth = if (onClose != null) DETAIL_CONTENT_MAX_WIDTH else Dp.Unspecified,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 96.dp))
    }
}
