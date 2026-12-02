package app.moneta.feature.categories.ui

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
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing

/** 64 high top bar: back arrow and title. */
@Composable
internal fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
        HeaderIcon("arrow_back", "Назад", onBack)
        Text(
            title,
            style = MonetaTheme.typography.titleLarge,
            color = MonetaTheme.colors.onSurface,
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.space2),
            maxLines = 1,
        )
    }
}

@Composable
private fun HeaderIcon(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = description, tint = MonetaTheme.colors.onSurfaceVariant)
    }
}
