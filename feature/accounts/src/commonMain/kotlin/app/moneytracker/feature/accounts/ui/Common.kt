package app.moneytracker.feature.accounts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing

/** 48 dp icon button of a screen header. */
@Composable
internal fun HeaderIconButton(icon: String, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.size(48.dp)) {
        MtIcon(icon, contentDescription = description, tint = MoneyTrackerTheme.colors.onSurface)
    }
}

/** Tonal plate with an `info` icon: explanations under the budget switch (flag and T13). */
@Composable
internal fun InfoPlate(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.md)
            .background(MoneyTrackerTheme.colors.surfaceContainerHigh)
            .padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.Top,
    ) {
        MtIcon("info", size = 18.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
        Text(text, style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}
