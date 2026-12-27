package app.moneta.feature.debts.person

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCardCloseButton
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.MtFabMenu
import app.moneta.core.designsystem.component.MtFieldEscape
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.navigation.DebtEntryRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.debts.ActionButton
import app.moneta.feature.debts.HeaderIconButton
import app.moneta.feature.debts.InfoPlate
import app.moneta.feature.debts.PersonAvatar
import app.moneta.feature.debts.logic.DebtPersonMapper
import app.moneta.feature.debts.logic.DebtPersonUi
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

internal const val CARD_HELP = "Выданный долг — расход из конверта, по умолчанию «Без категории». Возврат и взятый долг приходят в «Свободные»."

/**
 * The person's debts. As a screen of its own [onClose] is `null`: the header has «Назад» and closing goes back. In the
 * detail pane of a wide window [onClose] clears the selection, and there is no «Назад».
 */
@Composable
fun DebtPersonScreen(navigator: Navigator, payeeId: String, onClose: (() -> Unit)? = null) {
    val id = remember(payeeId) { PayeeId(Uuid.parse(payeeId)) }
    val viewModel = koinViewModel<DebtPersonViewModel> { parametersOf(id) }
    val back: (() -> Unit)? = if (onClose == null) navigator::navigateBack else null
    val state by viewModel.state.collectAsState()
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    var renameDialog by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        launch { viewModel.messages.collect { snackbar.showSnackbar(it) } }
        launch { viewModel.closed.collect { onClose?.invoke() ?: navigator.navigateBack() } }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        when (val current = state) {
            DebtPersonUiState.Loading -> Unit
            DebtPersonUiState.NotFound -> Row(Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                back?.let { HeaderIconButton("arrow_back", "Назад", it) }
                Text("Человек не найден", style = MonetaTheme.typography.titleLarge, color = MonetaTheme.colors.onSurface, modifier = Modifier.weight(1f))
                MtCardCloseButton()
            }
            is DebtPersonUiState.Content -> {
                val person = current.person
                PersonContent(
                    person,
                    onBack = back,
                    onEntry = { kind -> navigator.navigateTo(DebtEntryRoute(person.payeeId.value.toString(), kind)) },
                    onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
                )
                MtFabMenu(
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                    items = listOf(
                        FabMenuItem("Новая операция", "add") {
                            navigator.navigateTo(DebtEntryRoute(person.payeeId.value.toString(), person.defaultKind))
                        },
                        FabMenuItem("Переименовать", "edit") { renameDialog = true },
                        FabMenuItem("Удалить", "delete", danger = true) { viewModel.delete() },
                    ),
                )
                if (renameDialog) {
                    RenameDialog(person.name, onConfirm = { viewModel.rename(it); renameDialog = false }, onDismiss = { renameDialog = false })
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 96.dp))
    }
}

private val ADD_BUTTON_ROOM = 120.dp

@Composable
private fun PersonContent(
    person: DebtPersonUi,
    onBack: (() -> Unit)?,
    onEntry: (String) -> Unit,
    onOpenOperation: (OperationId) -> Unit,
) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1, end = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            if (onBack != null) HeaderIconButton("arrow_back", "Назад", onBack) else Spacer(Modifier.width(Spacing.space3))
            PersonAvatar(person.initial, person.color, size = 32.dp)
            val wide = isWideLayout()
            Text(
                person.name,
                style = MonetaTheme.typography.titleLarge,
                color = colors.onSurface,
                maxLines = 1,
                // A card leaves a long name little room next to «Добавить»: say that it is cut.
                softWrap = !wide,
                overflow = if (wide) TextOverflow.Ellipsis else TextOverflow.Clip,
                modifier = Modifier.weight(1f),
            )
            MtCardCloseButton()
            // On a wide window «Добавить» stands over the right end of the header.
            if (wide) Spacer(Modifier.width(ADD_BUTTON_ROOM))
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                    SaldoCard(person)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                        ActionButton("Дал", "call_made", { onEntry(DebtPersonMapper.KIND_GIVE) }, Modifier.weight(1f))
                        ActionButton("Взял", "call_received", { onEntry(DebtPersonMapper.KIND_TAKE) }, Modifier.weight(1f))
                        ActionButton(person.returnLabel, "undo", { onEntry(person.returnKind) }, Modifier.weight(1f))
                    }
                }
            }
            if (person.history.isNotEmpty()) {
                item { ListHeader(title = "История", trailing = "сальдо") }
                items(person.history, key = { it.operationId.value.toString() }) { row ->
                    OperationRow(
                        title = row.title,
                        subtitle = row.subtitle,
                        avatar = row.avatar,
                        amount = row.amount,
                        amountKind = row.amountKind,
                        onClick = { onOpenOperation(row.operationId) },
                        secondaryAmount = row.saldoAfter,
                        secondaryPrefix = "сальдо",
                    )
                }
            }
            item { InfoPlate(CARD_HELP, Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space4)) }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }
}

@Composable
private fun SaldoCard(person: DebtPersonUi) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(MtShapes.lg).background(colors.primaryContainer).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        if (person.settled) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                MtIcon("done_all", tint = colors.onPrimaryContainer)
                Text(person.settledTitle, style = MonetaTheme.typography.labelMedium, color = colors.onPrimaryContainer)
            }
            Text("0", style = MonetaTheme.amountTypography.large, color = colors.onPrimaryContainer)
            person.settledNote?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onPrimaryContainer) }
        } else {
            person.balances.forEach { balance ->
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                    Text(balance.title, style = MonetaTheme.typography.labelMedium, color = colors.onPrimaryContainer)
                    Amount(balance.amount, AmountKind.Balance, style = MonetaTheme.amountTypography.large, color = colors.onPrimaryContainer)
                    balance.details?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onPrimaryContainer) }
                }
            }
        }
    }
}

@Composable
internal fun RenameDialog(current: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Переименовать") },
        text = { MtFieldEscape { escape -> TextInputField("person", name, { name = it }, escape, placeholder = "Имя") } },
        confirmButton = { MtButton("Сохранить", { onConfirm(name) }, variant = ButtonVariant.Text, enabled = name.isNotBlank()) },
        dismissButton = { MtButton("Отмена", onDismiss, variant = ButtonVariant.Text) },
    )
}
