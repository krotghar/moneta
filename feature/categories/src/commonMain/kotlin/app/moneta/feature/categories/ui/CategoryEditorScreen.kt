package app.moneta.feature.categories.ui

import app.moneta.core.designsystem.component.rememberMtDone
import app.moneta.core.designsystem.component.MtLeaveEditor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.feature.categories.state.CategoryEditorState
import app.moneta.feature.categories.state.CategoryEditorViewModel
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun CategoryEditorScreen(categoryId: CategoryId?, onBack: () -> Unit) {
    val viewModel = koinViewModel<CategoryEditorViewModel>(parameters = { parametersOf(categoryId, null, null) })
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val dirty by viewModel.dirty.collectAsState()
    MtLeaveEditor(dirty, viewModel::discard, onBack, viewModel.isSaving)
    val done = rememberMtDone(onBack)
    LaunchedEffect(viewModel) { viewModel.closed.collect { done() } }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    val colors = MonetaTheme.colors
    Box(Modifier.fillMaxSize().background(colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(
                title = if (categoryId == null) "Новая категория" else "Категория",
                onBack = onBack,
            )
            when (val current = state) {
                CategoryEditorState.Loading -> Unit
                CategoryEditorState.NotFound ->
                    Text("Категория не найдена", Modifier.padding(Spacing.space4), color = colors.onSurfaceVariant)
                is CategoryEditorState.Ready ->
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.space4)) {
                        CategoryFormContent(current, viewModel, showSaveButton = false)
                        Box(Modifier.padding(bottom = 88.dp))
                    }
            }
        }
        (state as? CategoryEditorState.Ready)?.let { current ->
            MtFabStack(
                mainText = "Сохранить",
                mainIcon = "check",
                onMain = viewModel::save,
                items = if (current.canOfferDelete) {
                    listOf(FabMenuItem("Удалить категорию", "delete", danger = true) { confirmDelete = true })
                } else {
                    emptyList()
                },
                expanded = menuExpanded,
                onExpandedChange = { menuExpanded = it },
            )
        }
        val withMenu = (state as? CategoryEditorState.Ready)?.canOfferDelete == true
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (withMenu) 144.dp else 96.dp))
    }
    val ready = state as? CategoryEditorState.Ready
    if (confirmDelete && ready != null) {
        if (ready.canDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Удалить категорию?") },
                text = { Text("Категорию нельзя будет вернуть.") },
                confirmButton = {
                    MtButton("Удалить", { confirmDelete = false; viewModel.delete() }, variant = ButtonVariant.Text, contentColor = colors.error)
                },
                dismissButton = { MtButton("Отмена", { confirmDelete = false }, variant = ButtonVariant.Text) },
            )
        } else {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Отправить в архив?") },
                text = {
                    Text(
                        "В категории есть операции или подкатегории — удалить её нельзя. В архиве она скрыта из выбора, операции остаются." +
                            if (ready.recurringCount > 0) "\n\n" + recurringArchiveWarning(ready.recurringCount) else "",
                    )
                },
                confirmButton = { MtButton("В архив", { confirmDelete = false; viewModel.archive() }, variant = ButtonVariant.Text) },
                dismissButton = { MtButton("Отмена", { confirmDelete = false }, variant = ButtonVariant.Text) },
            )
        }
    }
}
