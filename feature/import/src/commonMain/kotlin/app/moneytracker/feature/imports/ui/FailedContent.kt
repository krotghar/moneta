package app.moneytracker.feature.imports.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.feature.imports.ImportFailure
import app.moneytracker.feature.imports.ui.text.text
import app.moneytracker.feature.imports.ui.text.title

@Composable
internal fun FailedContent(reason: ImportFailure, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    Column(
        modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        MtIcon(MtIcons.ERROR, size = 40.dp, tint = colors.error)
        Text(
            reason.title(),
            Modifier.fillMaxWidth(),
            style = MoneyTrackerTheme.typography.titleMedium,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            reason.text(),
            Modifier.fillMaxWidth(),
            style = MoneyTrackerTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
