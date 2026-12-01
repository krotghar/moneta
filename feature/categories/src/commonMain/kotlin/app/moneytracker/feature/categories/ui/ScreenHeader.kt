package app.moneytracker.feature.categories.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing

/** 64 high top bar: back arrow, title and an optional action icon on the right. */
@Composable
internal fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actionIcon: String? = null,
    actionDescription: String = "",
    onAction: () -> Unit = {},
) {
    Row(modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
        HeaderIcon("arrow_back", "Назад", onBack)
        Text(
            title,
            style = MoneyTrackerTheme.typography.titleLarge,
            color = MoneyTrackerTheme.colors.onSurface,
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.space2),
            maxLines = 1,
        )
        if (actionIcon != null) HeaderIcon(actionIcon, actionDescription, onAction)
    }
}

@Composable
private fun HeaderIcon(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = description, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}
