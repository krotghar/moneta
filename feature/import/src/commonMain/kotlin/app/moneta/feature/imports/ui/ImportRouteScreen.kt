package app.moneta.feature.imports.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.navigation.Navigator
import app.moneta.feature.imports.ImportUiState
import app.moneta.feature.imports.ImportViewModel
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun ImportRouteScreen(navigator: Navigator) {
    val viewModel = koinViewModel<ImportViewModel>()
    val state by viewModel.state.collectAsState()
    val tokenSaveFailed by viewModel.tokenSaveFailed.collectAsState()
    // Not rememberSaveable: the token must not end up in the saved Activity state.
    var tokenText by remember { mutableStateOf("") }
    val actions = remember(viewModel, navigator) {
        ImportActions(
            onClose = navigator::navigateBack,
            onBackToToken = viewModel::onDone,
            onStartWithToken = { text -> viewModel.onTokenEntered(text, remember = true) },
            onUseSavedToken = viewModel::onUseSavedToken,
            onForgetToken = viewModel::onForgetToken,
            onToggleRule = viewModel::onToggleRule,
            onSetAllRules = viewModel::onSetAllRules,
            onStartImport = viewModel::onStartImport,
            onRetry = viewModel::onRetry,
            onFinish = navigator::navigateBack,
        )
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state is ImportUiState.RuleSelection,
        onBackCompleted = actions.onBackToToken,
    )
    ImportScreen(state, tokenSaveFailed, tokenText, { tokenText = it }, actions)
}
