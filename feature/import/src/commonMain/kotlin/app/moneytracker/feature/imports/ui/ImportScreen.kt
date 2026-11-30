package app.moneytracker.feature.imports.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.feature.imports.ui.model.confirmLabel
import app.moneytracker.feature.imports.ui.model.progressModel
import app.moneytracker.feature.imports.ui.model.selectedLabel
import app.moneytracker.feature.imports.ui.model.summaryModel
import app.moneytracker.feature.imports.ui.text.ImportTexts

/** Everything the screen can ask for; the stateful layer maps it to the view model and the navigator. */
internal class ImportActions(
    val onClose: () -> Unit = {},
    val onBackToToken: () -> Unit = {},
    val onStartWithToken: (String) -> Unit = {},
    val onUseSavedToken: () -> Unit = {},
    val onForgetToken: () -> Unit = {},
    val onToggleRule: (String) -> Unit = {},
    val onSetAllRules: (Boolean) -> Unit = {},
    val onStartImport: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onFinish: () -> Unit = {},
)

/** The whole import flow for [state]; stateless, so that snapshots can draw it. The theme is set by the caller. */
@Composable
internal fun ImportScreen(
    state: ImportUiState,
    tokenSaveFailed: Boolean,
    tokenText: String,
    onTokenTextChange: (String) -> Unit,
    actions: ImportActions,
    modifier: Modifier = Modifier,
) {
    val title = if (state is ImportUiState.RuleSelection) ImportTexts.RULES_TITLE else ImportTexts.SCREEN_TITLE
    val onBack: (() -> Unit)? = when (state) {
        is ImportUiState.TokenInput, is ImportUiState.Failed -> actions.onClose
        is ImportUiState.RuleSelection -> actions.onBackToToken
        ImportUiState.Loading, is ImportUiState.Importing, is ImportUiState.Summary -> null
    }
    ImportScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        bottomBar = { ImportBottomBar(state, tokenText, actions) },
    ) { contentModifier ->
        when (state) {
            is ImportUiState.TokenInput -> TokenContent(state, tokenText, onTokenTextChange, actions, contentModifier)
            ImportUiState.Loading, is ImportUiState.Importing ->
                ProgressContent(progressModel(state), contentModifier)
            is ImportUiState.RuleSelection -> RulesContent(state, actions, contentModifier)
            is ImportUiState.Summary ->
                SummaryContent(summaryModel(state.report, state.accountNames, tokenSaveFailed), contentModifier)
            is ImportUiState.Failed -> FailedContent(state.reason, contentModifier)
        }
    }
}

@Composable
private fun ImportScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier,
    bottomBar: @Composable () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Column(
        modifier.fillMaxSize().background(MoneyTrackerTheme.colors.surface).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                ImportIconButton(
                    icon = "arrow_back",
                    contentDescription = ImportTexts.BACK,
                    onClick = onBack,
                    tint = MoneyTrackerTheme.colors.onSurface,
                )
            }
            Text(
                title,
                Modifier.padding(start = Spacing.space2),
                style = MoneyTrackerTheme.typography.titleLarge,
                color = MoneyTrackerTheme.colors.onSurface,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content(Modifier.fillMaxSize()) }
        bottomBar()
    }
}

/** 48 dp icon button with a spoken label; the header «Назад» and the token field actions. */
@Composable
internal fun ImportIconButton(
    icon: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MoneyTrackerTheme.colors.onSurfaceVariant,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        MtIcon(icon, contentDescription = contentDescription, tint = tint)
    }
}

@Composable
private fun ImportBottomBar(state: ImportUiState, tokenText: String, actions: ImportActions) {
    when (state) {
        is ImportUiState.TokenInput -> ButtonRow {
            MtButton(ImportTexts.CANCEL, actions.onClose, variant = ButtonVariant.Text)
            MtButton(
                text = ImportTexts.START_IMPORT,
                onClick = {
                    if (tokenText.isNotBlank()) actions.onStartWithToken(tokenText) else actions.onUseSavedToken()
                },
                icon = "download",
                enabled = tokenText.isNotBlank() || state.hasSavedToken,
            )
        }
        is ImportUiState.RuleSelection -> Column {
            HorizontalDivider(color = MoneyTrackerTheme.colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth().padding(Spacing.space4),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectedLabel(state.selected.size, state.candidates.size),
                    Modifier.weight(1f),
                    style = MoneyTrackerTheme.typography.bodyMedium,
                    color = MoneyTrackerTheme.colors.onSurface,
                )
                MtButton(confirmLabel(state.selected.size), actions.onStartImport)
            }
        }
        is ImportUiState.Summary -> ButtonRow { MtButton(ImportTexts.DONE, actions.onFinish) }
        is ImportUiState.Failed -> ButtonRow {
            MtButton(ImportTexts.CANCEL, actions.onClose, variant = ButtonVariant.Text)
            MtButton(ImportTexts.RETRY, actions.onRetry)
        }
        ImportUiState.Loading, is ImportUiState.Importing -> Unit
    }
}

@Composable
private fun ButtonRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
