package app.moneytracker.feature.backup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs

/** Section caption (`mt-caption`): 11/16, uppercase, [first] sections sit closer to the top bar. */
@Composable
internal fun SectionCaption(text: String, modifier: Modifier = Modifier, first: Boolean = false) {
    Text(
        text = text.uppercase(),
        style = MoneyTrackerTheme.typography.labelSmall,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(
            start = Spacing.space4,
            end = Spacing.space4,
            top = if (first) Spacing.space2 else Spacing.space4,
            bottom = Spacing.space1,
        ),
    )
}

/** Settings row (`mt-acc`): avatar, title with subtitle, then [trailing] (a chevron by default, `null` for none). */
@Composable
internal fun SettingsRow(
    icon: String,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = { ChevronTrailing() },
) {
    val colors = MoneyTrackerTheme.colors
    val clickable = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(clickable)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(colors.surfaceContainerHigh, MtShapes.full),
            contentAlignment = Alignment.Center,
        ) {
            MtIcon(icon, tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MoneyTrackerTheme.typography.bodyLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    withCurrencyGlyphs(subtitle),
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun ChevronTrailing() {
    MtIcon("chevron_right", tint = MoneyTrackerTheme.colors.onSurfaceVariant)
}

/** Current value on the right of a settings row: `label-large` in `primary`, or in the disabled colour. */
@Composable
internal fun CurrencyTrailing(label: String, enabled: Boolean = true) {
    val colors = MoneyTrackerTheme.colors
    Text(
        withCurrencyGlyphs(label),
        style = MoneyTrackerTheme.typography.labelLarge,
        color = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
        maxLines = 1,
    )
}
