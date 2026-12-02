package app.moneta.feature.imports.ui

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
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.imports.ImportFailure
import app.moneta.feature.imports.ui.text.text
import app.moneta.feature.imports.ui.text.title

@Composable
internal fun FailedContent(reason: ImportFailure, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Column(
        modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        MtIcon(MtIcons.ERROR, size = 40.dp, tint = colors.error)
        Text(
            reason.title(),
            Modifier.fillMaxWidth(),
            style = MonetaTheme.typography.titleMedium,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            reason.text(),
            Modifier.fillMaxWidth(),
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
