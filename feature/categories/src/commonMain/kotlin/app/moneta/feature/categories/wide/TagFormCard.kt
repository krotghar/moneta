package app.moneta.feature.categories.wide

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.tag.TagId
import app.moneta.feature.categories.state.TagEditorState
import app.moneta.feature.categories.state.TagEditorViewModel
import app.moneta.feature.categories.state.TagOutcome
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The form of a new ([id] is `null`) or an existing tag. */
@Composable
internal fun TagFormCard(id: TagId?, onSaved: (TagId) -> Unit, onClosed: () -> Unit) {
    val viewModel = koinViewModel<TagEditorViewModel>(parameters = { parametersOf(id) })
    val state by viewModel.state.collectAsState()
    val dirty by viewModel.dirty.collectAsState()
    val ready = state as? TagEditorState.Ready
    if (ready == null) {
        Column(Modifier.fillMaxSize()) {
            MtCardHeader("Метка", onClosed)
            if (state == TagEditorState.NotFound) CardHint("Метка не найдена")
        }
        return
    }
    val form = rememberMtFormState()
    // Ctrl/Cmd+Z now means this save, which has no step to undo yet, not the edit before.
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && form.saving }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        MtCardForm(
            title = if (id == null) "Новая метка" else "Изменить метку",
            dirty = dirty,
            onSave = {
                error = null
                viewModel.submit { outcome ->
                    when (outcome) {
                        is TagOutcome.Saved -> form.saved { onSaved(outcome.id) }
                        is TagOutcome.Invalid -> {
                            error = outcome.text
                            form.failed(outcome.field)
                        }
                        is TagOutcome.Failed -> {
                            form.failed()
                            scope.launch { snackbar.showSnackbar(outcome.text) }
                        }
                    }
                }
            },
            onClose = onClosed,
            state = form,
        ) {
            MtTextFormField(
                label = "Название",
                value = ready.name,
                onValueChange = viewModel::setName,
                modifier = Modifier.formField(form, TagEditorViewModel.NAME_FIELD, first = true),
                error = error?.takeIf { ready.name.isBlank() },
            )
            Text("Цвет подберётся сам", style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 60.dp))
    }
}
