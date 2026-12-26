package app.moneta.feature.categories.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFieldEscape
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.categories.logic.CategoriesTree
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.logic.PayeesList
import app.moneta.feature.categories.state.PayeesState
import app.moneta.feature.categories.state.PayeesViewModel
import org.koin.compose.viewmodel.koinViewModel

/** What is open over the list. */
private sealed interface PayeeDialog {
    data class Actions(val payee: PayeeRowUi) : PayeeDialog
    data class Rename(val payee: PayeeRowUi) : PayeeDialog
    data class PickTarget(val payee: PayeeRowUi) : PayeeDialog
    data class ConfirmMerge(val from: PayeeRowUi, val into: PayeeRowUi) : PayeeDialog
}

@Composable
internal fun PayeesScreen(onBack: () -> Unit) {
    val viewModel = koinViewModel<PayeesViewModel>()
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    PayeesContent(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        onQuery = viewModel::setQuery,
        onRename = viewModel::rename,
        onMerge = viewModel::merge,
        onDelete = viewModel::delete,
    )
}

@Composable
internal fun PayeesContent(
    state: PayeesState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onQuery: (String) -> Unit,
    onRename: (PayeeId, String) -> Unit,
    onMerge: (from: PayeeId, into: PayeeId) -> Unit,
    onDelete: (PayeeId) -> Unit,
) {
    val colors = MonetaTheme.colors
    var dialog by remember { mutableStateOf<PayeeDialog?>(null) }
    Box(Modifier.fillMaxSize().background(colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(title = "Получатели", onBack = onBack)
            SearchField(
                text = state.query,
                onText = onQuery,
                placeholder = "Найти",
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            )
            LazyColumn(Modifier.weight(1f)) {
                if (!state.isLoading && state.rows.isEmpty()) {
                    item {
                        Text(
                            if (state.query.isBlank()) EMPTY_TEXT else "Никого не нашлось",
                            style = MonetaTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.space4),
                        )
                    }
                }
                items(state.rows, key = { it.id.value.toString() }) { row ->
                    PayeeRow(row) { dialog = PayeeDialog.Actions(row) }
                }
                item { Spacer(Modifier.height(Spacing.space4)) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = Spacing.space4))
    }
    when (val open = dialog) {
        is PayeeDialog.Actions -> ActionsSheet(
            payee = open.payee,
            onRename = { dialog = PayeeDialog.Rename(open.payee) },
            onMerge = { dialog = PayeeDialog.PickTarget(open.payee) },
            onDelete = {
                onDelete(open.payee.id)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is PayeeDialog.Rename -> RenameDialog(
            payee = open.payee,
            onSave = { name ->
                onRename(open.payee.id, name)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is PayeeDialog.PickTarget -> TargetSheet(
            from = open.payee,
            candidates = state.all.filter { it.id != open.payee.id },
            onPick = { dialog = PayeeDialog.ConfirmMerge(open.payee, it) },
            onDismiss = { dialog = null },
        )
        is PayeeDialog.ConfirmMerge -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Объединить с «${open.into.name}»?") },
            text = { Text(mergeConsequence(open.from, open.into)) },
            confirmButton = {
                MtButton("Объединить", {
                    onMerge(open.from.id, open.into.id)
                    dialog = null
                }, variant = ButtonVariant.Text)
            },
            dismissButton = { MtButton("Отмена", { dialog = null }, variant = ButtonVariant.Text) },
        )
        null -> Unit
    }
}

internal const val EMPTY_TEXT = "Получателей пока нет — они появляются, когда их указывают на вводе операции"

/** `12 операций и 1 регулярный платёж перейдут к «Ереван Сити», «Yerevan City» удалится. Отменить нельзя.` */
internal fun mergeConsequence(from: PayeeRowUi, into: PayeeRowUi): String {
    val counts = listOf(from.operationCount, from.ruleCount).filter { it > 0 }
    val parts = buildList {
        if (from.operationCount > 0) add(CategoriesTree.operationsText(from.operationCount))
        if (from.ruleCount > 0) add(PayeesList.rulesText(from.ruleCount))
    }
    val verb = counts.singleOrNull()?.let { ruPlural(it, "перейдёт", "перейдут", "перейдут") } ?: "перейдут"
    val moved = if (parts.isEmpty()) "Операций у него нет" else "${parts.joinToString(" и ")} $verb к «${into.name}»"
    return "$moved, «${from.name}» удалится. Отменить нельзя."
}

@Composable
private fun PayeeRow(row: PayeeRowUi, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        val visual = row.visual
        if (visual != null) CategoryAvatar(visual.icon, visual.color) else CategoryAvatar("storefront", CategoryColor.Graphite)
        Column(Modifier.weight(1f)) {
            Text(row.name, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.subtitle, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionsSheet(payee: PayeeRowUi, onRename: () -> Unit, onMerge: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = colors.scrim,
        containerColor = colors.surfaceContainerLow,
        shape = MtShapes.sheet,
    ) {
        DialogSystemBars()
        Text(
            payee.name,
            style = MonetaTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        )
        Text(
            payee.subtitle,
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.space4),
        )
        Spacer(Modifier.height(Spacing.space2))
        ActionRow("edit", "Переименовать", null, enabled = true, onClick = onRename)
        ActionRow("call_merge", "Объединить с…", "операции перейдут к выбранному, этот удалится", enabled = true, onClick = onMerge)
        ActionRow(
            "delete",
            "Удалить",
            if (payee.deletable) null else "только без операций и регулярных платежей — объедините с другим",
            enabled = payee.deletable,
            onClick = onDelete,
        )
        Spacer(Modifier.height(Spacing.space6))
    }
}

@Composable
private fun ActionRow(icon: String, title: String, subtitle: String?, enabled: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space4),
    ) {
        MtIcon(icon, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
            if (subtitle != null) Text(subtitle, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private const val DISABLED_ALPHA = 0.38f

@Composable
private fun RenameDialog(payee: PayeeRowUi, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(payee.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Переименовать") },
        text = {
            MtFieldEscape { escape ->
                OutlinedTextField(value = name, onValueChange = { name = it }, modifier = escape, label = { Text("Название") }, singleLine = true)
            }
        },
        confirmButton = { MtButton("Сохранить", { onSave(name) }, variant = ButtonVariant.Text, enabled = name.isNotBlank()) },
        dismissButton = { MtButton("Отмена", onDismiss, variant = ButtonVariant.Text) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TargetSheet(from: PayeeRowUi, candidates: List<PayeeRowUi>, onPick: (PayeeRowUi) -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    var query by remember { mutableStateOf("") }
    val shown = candidates.filter { query.isBlank() || query.trim().lowercase() in it.name.lowercase() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = colors.scrim,
        containerColor = colors.surfaceContainerLow,
        shape = MtShapes.sheet,
    ) {
        DialogSystemBars()
        Text(
            "Объединить «${from.name}» с…",
            style = MonetaTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        )
        MtFieldEscape { escape ->
            SearchField(query, { query = it }, "Найти", escape.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2))
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(shown, key = { it.id.value.toString() }) { row -> PayeeRow(row) { onPick(row) } }
            item { Spacer(Modifier.height(Spacing.space6)) }
        }
    }
}

@Composable
private fun SearchField(text: String, onText: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(
        modifier.height(48.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh).padding(start = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon("search", tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text(placeholder, style = MonetaTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
            BasicTextField(
                value = text,
                onValueChange = onText,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MonetaTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (text.isNotEmpty()) {
            IconButton(onClick = { onText("") }, modifier = Modifier.semantics { contentDescription = "Очистить" }) {
                MtIcon("close", tint = colors.onSurfaceVariant)
            }
        } else {
            Spacer(Modifier.width(Spacing.space4))
        }
    }
}
