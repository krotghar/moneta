package app.moneta.feature.accounts.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.moneta.core.navigation.Navigator
import org.koin.compose.viewmodel.koinViewModel

/** Creating an account (`AccountEditorRoute()` without an id). */
@Composable
fun AccountFormScreen(navigator: Navigator) {
    val viewModel = koinViewModel<AccountEditorViewModel>()
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.closed.collect { navigator.navigateBack() } }
    Box(Modifier.fillMaxSize()) {
        when (val current = state) {
            AccountEditorUiState.Loading -> Unit
            is AccountEditorUiState.Ready -> AccountFormContent(
                title = "Новый счёт",
                initial = current.initial,
                today = current.today,
                onSave = viewModel::save,
                onBack = navigator::navigateBack,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 96.dp))
    }
}
