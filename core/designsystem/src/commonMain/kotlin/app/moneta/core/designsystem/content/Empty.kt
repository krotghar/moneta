package app.moneta.core.designsystem.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing

/** Nothing to show: a sign, one phrase and, maybe, the button of the platform. */
@Composable
fun MtEmpty(icon: String, title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().heightIn(min = 320.dp).padding(horizontal = Spacing.space8, vertical = Spacing.space6),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MtIcon(icon, size = 48.dp, tint = MonetaTheme.colors.outline)
        Text(
            title,
            style = MonetaTheme.roles.row.copy(fontWeight = FontWeight.SemiBold),
            color = MonetaTheme.colors.onSurface,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}
