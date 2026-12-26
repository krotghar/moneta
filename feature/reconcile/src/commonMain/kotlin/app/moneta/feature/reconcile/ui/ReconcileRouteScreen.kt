package app.moneta.feature.reconcile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountId
import app.moneta.core.navigation.Navigator
import app.moneta.feature.reconcile.logic.FileUi
import app.moneta.feature.reconcile.logic.ReconcileArgs
import app.moneta.feature.reconcile.logic.ReconcileEdits
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.feature.reconcile.logic.ReconcilePage
import app.moneta.feature.reconcile.logic.ReconcileTexts
import app.moneta.feature.reconcile.logic.ReconcileViewModel
import app.moneta.feature.reconcile.ui.picker.rememberStatementFilePicker
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

/** Reconciliation of an account with a bank statement; [accountId] is the UUID string of the route. */
@Composable
internal fun ReconcileRouteScreen(navigator: Navigator, accountId: String?) {
    val id = remember(accountId) { accountId?.let { runCatching { AccountId(Uuid.parse(it)) }.getOrNull() } }
    val wide = isWideLayout()
    val viewModel = koinViewModel<ReconcileViewModel>(key = "reconcile-$accountId") { parametersOf(ReconcileArgs(id, wide)) }
    ReconcileScreen(viewModel, navigator, koinInject(), koinInject())
}

/** The screens of the flow over [viewModel]; the route screen and the desktop preview both draw it. */
@Composable
internal fun ReconcileScreen(
    viewModel: ReconcileViewModel,
    navigator: Navigator,
    memory: ReconcileMemory,
    edits: ReconcileEdits,
    clock: TimeSource = TimeSource.Monotonic,
) {
    val state by viewModel.ui.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val result = snackbar.showSnackbar(
                message.text,
                actionLabel = message.undo?.let { ReconcileTexts.UNDO },
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) message.undo?.let(viewModel::undo)
        }
    }
    val wide = isWideLayout()
    // Again once a file is there: it takes the place of the earlier one of the account.
    LaunchedEffect(viewModel, wide, state.file is FileUi.Loaded) { if (wide) memory.keep(viewModel.kept) }
    // The wide actions take themselves back through the shell; here only why one was not written.
    if (wide) LaunchedEffect(edits) { edits.messages.collect { snackbar.showSnackbar(it) } }
    val currentWide by rememberUpdatedState(wide)
    val picker = rememberStatementFilePicker(
        onPicked = { file ->
            if (currentWide) {
                viewModel.pickedFile(file.name, file.bytes) { before, change ->
                    edits.replaceSession(viewModel.kept, ReconcileTexts.STATEMENT_CHANGED, before, change)
                }
            } else {
                viewModel.pickedFile(file.name, file.bytes)
            }
        },
        onError = {
            if (currentWide) {
                edits.replaceSession(viewModel.kept, ReconcileTexts.STATEMENT_CHANGED, change = viewModel::pickFailed)
            } else {
                viewModel.pickFailed()
            }
        },
    )
    val selectAccount: (AccountId) -> Unit = { id ->
        if (!wide) {
            viewModel.selectAccount(id)
        } else if (id != state.selectedAccountId) {
            edits.replaceSession(viewModel.kept, ReconcileTexts.ACCOUNT_CHANGED) { viewModel.selectAccount(id) }
        }
    }
    // On a wide screen «back» leaves the reconciliation: the result is remembered.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = !wide && state.page == ReconcilePage.Result,
        onBackCompleted = viewModel::back,
    )
    val actions = remember(viewModel, navigator) {
        SheetActions(
            onDismiss = viewModel::closeSheet,
            onLinkAndFix = viewModel::linkAndFix,
            onAddAsOperation = { index -> viewModel.addAsOperation(index)?.let(navigator::navigateTo) },
            onIgnoreRow = viewModel::ignoreRow,
            onKeep = viewModel::keep,
            onMove = viewModel::moveToAccount,
            onDelete = viewModel::deleteOperation,
        )
    }
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val result = state.result
        if (state.page != ReconcilePage.Result) {
            ReconcileStartContent(
                state = state,
                onClose = navigator::navigateBack,
                onSelectAccount = selectAccount,
                onPick = picker::pick,
                onCompare = viewModel::compare,
            )
        } else if (wide) {
            val table by viewModel.wide.collectAsState()
            table?.let { shown ->
                WideReconcileScreen(
                    result = shown,
                    state = state,
                    kept = viewModel.kept,
                    edits = edits,
                    current = { viewModel.wide.value },
                    onBack = navigator::navigateBack,
                    onSelectAccount = selectAccount,
                    onPickFile = picker::pick,
                    onShowMatched = viewModel::showMatched,
                    onAdd = { index -> viewModel.addAsOperation(index)?.let(navigator::navigateTo) },
                    clock = clock,
                )
            }
        } else if (result != null) {
            val moving = rememberSaveable(state.sheet?.key()) { mutableStateOf(false) }
            ReconcileResultContent(
                result = result,
                onBack = viewModel::back,
                onSelectTab = viewModel::selectTab,
                onOpenRow = viewModel::openRow,
                onOpenOperation = viewModel::openOperation,
                onShowAllMatched = viewModel::showAllMatched,
                onMarkMatched = viewModel::markMatched,
            )
            state.sheet?.let { ReconcileRowSheet(it, actions, moving) }
        }
        val bottom = if (state.page == ReconcilePage.Result) 16.dp else 96.dp
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = bottom))
    }
}
