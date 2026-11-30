package app.moneytracker.feature.imports.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.backhandler.BackHandler
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.feature.imports.ImportViewModel
import org.koin.compose.viewmodel.koinViewModel

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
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
    BackHandler(enabled = state is ImportUiState.RuleSelection, onBack = actions.onBackToToken)
    ImportScreen(state, tokenSaveFailed, tokenText, { tokenText = it }, actions)
}
