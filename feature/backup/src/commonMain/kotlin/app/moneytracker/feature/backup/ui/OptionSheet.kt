package app.moneytracker.feature.backup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.DialogSystemBars
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs

/** Bottom sheet with a scrollable single choice: a radio row per option. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> OptionSheet(
    title: String,
    hint: String?,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = MtShapes.sheet,
        containerColor = colors.surfaceContainerLow,
        scrimColor = colors.scrim,
    ) {
        DialogSystemBars()
        Column(Modifier.navigationBarsPadding().padding(bottom = Spacing.space4)) {
            Column(
                Modifier.padding(horizontal = Spacing.space4),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, style = typography.titleMedium, color = colors.onSurface)
                if (hint != null) Text(hint, style = typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = Spacing.space4),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Text(withCurrencyGlyphs(label), style = typography.bodyLarge, color = colors.onSurface)
                    }
                }
            }
        }
    }
}
