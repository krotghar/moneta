package app.moneta.feature.backup.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import app.moneta.feature.backup.di.signInApprovalOnPlatform
import app.moneta.feature.backup.settings.ReportForm
import app.moneta.feature.backup.settings.SettingsViewModel

/** Opens the sign-in dialogs; `null` — the row is not shown. */
internal class SignInActions(val toSite: (() -> Unit)?, val toWeb: (() -> Unit)?, val assistant: (() -> Unit)?)

/** What the settings screen does besides its rows: opens the addresses [viewModel] asks for and holds the sign-in dialogs. */
@Composable
internal fun settingsHost(viewModel: SettingsViewModel, snackbar: SnackbarHostState): SignInActions {
    val reportAvailable by viewModel.reportAvailable.collectAsState()
    val signInIdentity by viewModel.signInIdentity.collectAsState()
    val webSignInMember by viewModel.webSignInMember.collectAsState()
    val connectorSignInMember by viewModel.connectorSignInMember.collectAsState()
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(viewModel) {
        viewModel.openUrl.collect { url ->
            if (runCatching { uriHandler.openUri(url) }.isFailure) snackbar.showSnackbar(ReportForm.NO_BROWSER)
        }
    }
    LaunchedEffect(viewModel) { viewModel.formBlocked.collect { snackbar.showSnackbar(ReportForm.BLOCKED) } }
    var signInVisible by rememberSaveable { mutableStateOf(false) }
    val identity = signInIdentity
    if (signInVisible && identity != null) {
        ReportSignInDialog(
            identity = identity,
            approve = viewModel::approveSignIn,
            onDismiss = { signInVisible = false },
        )
    }
    var webSignInVisible by rememberSaveable { mutableStateOf(false) }
    val webMember = webSignInMember
    if (webSignInVisible && webMember != null) {
        WebSignInDialog(
            member = webMember,
            inspect = viewModel::inspectWebSignIn,
            approve = viewModel::approveWebSignIn,
            onDismiss = { webSignInVisible = false },
        )
    }
    var connectorSignInVisible by rememberSaveable { mutableStateOf(false) }
    val connectorMember = connectorSignInMember
    if (connectorSignInVisible && connectorMember != null) {
        ConnectorSignInDialog(
            member = connectorMember,
            inspect = viewModel::inspectConnectorSignIn,
            approve = viewModel::approveConnectorSignIn,
            onDismiss = { connectorSignInVisible = false },
        )
    }
    return SignInActions(
        toSite = if (signInApprovalOnPlatform && reportAvailable && signInIdentity != null) ({ signInVisible = true }) else null,
        toWeb = if (signInApprovalOnPlatform && webSignInMember != null) ({ webSignInVisible = true }) else null,
        assistant = if (signInApprovalOnPlatform && connectorSignInMember != null) ({ connectorSignInVisible = true }) else null,
    )
}
