package app.moneytracker.feature.imports.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.Amount
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.feature.imports.ui.model.RuleRow
import app.moneytracker.feature.imports.ui.model.ruleRow
import app.moneytracker.feature.imports.ui.model.rulesHeader
import app.moneytracker.feature.imports.ui.model.selectAllLabel
import app.moneytracker.feature.imports.ui.text.ImportTexts

@Composable
internal fun RulesContent(
    state: ImportUiState.RuleSelection,
    actions: ImportActions,
    modifier: Modifier = Modifier,
) {
    val total = state.candidates.size
    val selectedCount = state.selected.size
    val rows = state.candidates.map { ruleRow(it, it.zenId in state.selected) }
    val colors = MoneyTrackerTheme.colors
    Column(modifier) {
        Column(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
            verticalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            Text(
                ImportTexts.RULES_INTRO,
                style = MoneyTrackerTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    rulesHeader(total),
                    style = MoneyTrackerTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                )
                MtButton(
                    text = selectAllLabel(selectedCount, total),
                    onClick = { actions.onSetAllRules(!(total > 0 && selectedCount == total)) },
                    variant = ButtonVariant.Text,
                )
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(rows, key = { it.zenId }) { row ->
                RuleItem(row, onToggle = { actions.onToggleRule(row.zenId) })
            }
        }
    }
}

@Composable
private fun RuleItem(row: RuleRow, onToggle: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .toggleable(value = row.checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(start = Spacing.space2, end = Spacing.space4, top = Spacing.space1, bottom = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = row.checked,
            onCheckedChange = null,
            modifier = Modifier.width(40.dp),
            colors = CheckboxDefaults.colors(
                checkedColor = colors.primary,
                checkmarkColor = colors.onPrimary,
                uncheckedColor = colors.onSurfaceVariant,
            ),
        )
        Column(Modifier.weight(1f)) {
            Text(
                row.title,
                style = MoneyTrackerTheme.typography.bodyLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.subtitle,
                style = MoneyTrackerTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (row.note != null) {
                Text(
                    row.note,
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Amount(row.amount, row.amountKind)
    }
}
