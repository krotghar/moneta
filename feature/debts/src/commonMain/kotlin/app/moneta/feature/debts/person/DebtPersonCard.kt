package app.moneta.feature.debts.person

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.SecondaryAmount
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.debts.logic.DebtHistoryRowUi
import app.moneta.feature.debts.logic.DebtPersonMapper
import app.moneta.feature.debts.logic.DebtPersonUi
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

/**
 * The person in the card of a wide window. [onGone] — there is no such person any more; [onDebt] gets the name of a
 * `DebtEntryKind`.
 */
@Composable
fun DebtPersonCard(
    payeeId: String,
    onClose: () -> Unit,
    onGone: () -> Unit,
    onDebt: (kind: String) -> Unit,
    onOpenOperation: (OperationId) -> Unit,
) {
    val id = remember(payeeId) { PayeeId(Uuid.parse(payeeId)) }
    val viewModel = koinViewModel<DebtPersonViewModel> { parametersOf(id) }
    val state by viewModel.state.collectAsState()
    var renameDialog by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(state is DebtPersonUiState.NotFound) {
        if (state is DebtPersonUiState.NotFound) gone()
    }
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && viewModel.writing }

    Box(Modifier.fillMaxSize()) {
        val person = (state as? DebtPersonUiState.Content)?.person
        if (person == null) {
            MtCardHeader("Долги", onClose)
        } else {
            Column(Modifier.fillMaxSize()) {
                MtCardHeader(person.name, onClose) {
                    MtMoreButton(
                        listOf(
                            FabMenuItem("Переименовать", "edit") { renameDialog = true },
                            FabMenuItem("Удалить", "delete", danger = true) { viewModel.delete(undoable = true) },
                        ),
                    )
                }
                CardBody(person, onDebt, onOpenOperation)
            }
            if (renameDialog) {
                RenameDialog(
                    person.name,
                    onConfirm = {
                        viewModel.rename(it, undoable = true)
                        renameDialog = false
                    },
                    onDismiss = { renameDialog = false },
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
}

@Composable
private fun CardBody(person: DebtPersonUi, onDebt: (String) -> Unit, onOpenOperation: (OperationId) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Saldo(person) }
        item { Actions(person, onDebt) }
        if (person.history.isNotEmpty()) {
            item { ListHeader(title = "История", trailing = "сальдо") }
            items(person.history, key = { it.operationId.value.toString() }) { row ->
                HistoryRow(row) { onOpenOperation(row.operationId) }
            }
        }
        item {
            Text(
                CARD_HELP,
                Modifier.padding(Spacing.space4),
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.onSurfaceVariant,
            )
        }
    }
}

/** The row of the history without an avatar: with it the card of 296 cuts «Взял в долг» short. */
@Composable
private fun HistoryRow(row: DebtHistoryRowUi, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Spacing.space4, vertical = Spacing.space2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
            Text(row.title, Modifier.weight(1f), style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
            Amount(row.amount, row.amountKind, style = MonetaTheme.amountTypography.small)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            Text(row.subtitle, Modifier.weight(1f), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            SecondaryAmount(row.saldoAfter, prefix = "сальдо")
        }
    }
}

@Composable
private fun Saldo(person: DebtPersonUi) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        if (person.settled) {
            Column {
                Text(person.settledTitle, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
                person.settledNote?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            }
        } else {
            person.balances.forEach { balance ->
                Column {
                    Text(balance.title, style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Amount(balance.amount, AmountKind.Balance, style = MonetaTheme.amountTypography.large, color = colors.onSurface)
                    balance.details?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                }
            }
        }
    }
}

/** The return comes first while something is owed; «ещё» goes the way the debt already goes, both ways if both do. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(person: DebtPersonUi, onDebt: (String) -> Unit) {
    val owedToUser = person.balances.any { it.title == DebtPersonMapper.OWED_TITLE }
    val userOwes = person.balances.any { it.title == DebtPersonMapper.OWE_TITLE }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        if (person.settled) {
            WideButton("Дал", { onDebt(DebtPersonMapper.KIND_GIVE) }, style = WideButtonStyle.Outlined, icon = "call_made")
            WideButton("Взял", { onDebt(DebtPersonMapper.KIND_TAKE) }, style = WideButtonStyle.Outlined, icon = "call_received")
        } else {
            WideButton(person.returnLabel, { onDebt(person.returnKind) }, icon = "undo")
            if (owedToUser) {
                WideButton("Дать ещё", { onDebt(DebtPersonMapper.KIND_GIVE) }, style = WideButtonStyle.Outlined, icon = "call_made")
            }
            if (userOwes) {
                WideButton("Взять ещё", { onDebt(DebtPersonMapper.KIND_TAKE) }, style = WideButtonStyle.Outlined, icon = "call_received")
            }
        }
    }
}
