package app.moneta.app.palette

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing

/** «Сочетания клавиш», in two columns. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KeySheet(onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    MtAdaptiveSheet(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = Spacing.space6, end = Spacing.space6, bottom = Spacing.space6),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Сочетания клавиш", style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                keyList.chunked((keyList.size + 1) / 2).forEach { column ->
                    Column(Modifier.weight(1f)) { column.forEach { KeyRow(it) } }
                }
            }
            Text("На Mac вместо Ctrl — Cmd.", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun KeyRow(line: KeyLine) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(line.action, Modifier.weight(1f), style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
        Text(
            line.keys,
            Modifier.clip(MtShapes.xs).background(colors.surfaceContainerHighest).padding(horizontal = 6.dp, vertical = 2.dp),
            style = MonetaTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
    }
}
