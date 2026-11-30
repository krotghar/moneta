package app.moneytracker.feature.categories.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.feature.categories.state.CategoryEditorState
import app.moneytracker.feature.categories.state.CategoryEditorViewModel
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun CategoryEditorScreen(categoryId: CategoryId?, onBack: () -> Unit) {
    val viewModel = koinViewModel<CategoryEditorViewModel>(parameters = { parametersOf(categoryId, null, null) })
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.closed.collect { onBack() } }
    val colors = MoneyTrackerTheme.colors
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
                        CategoryFormContent(current, viewModel)
                        Box(Modifier.padding(bottom = 24.dp))
                    }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
