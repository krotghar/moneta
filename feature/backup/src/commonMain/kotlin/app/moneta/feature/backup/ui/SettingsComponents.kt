package app.moneta.feature.backup.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** Section caption (`mt-caption`): 11/16, uppercase, [first] sections sit closer to the top bar. */
@Composable
internal fun SectionCaption(text: String, modifier: Modifier = Modifier, first: Boolean = false) {
    Text(
        text = text.uppercase(),
        style = MonetaTheme.typography.labelSmall,
        color = MonetaTheme.colors.onSurfaceVariant,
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
    subtitleIcon: String? = null,
    subtitleColor: Color? = null,
    below: (@Composable () -> Unit)? = null,
    badge: Boolean = false,
) {
    val colors = MonetaTheme.colors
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
            if (badge) {
                Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(colors.error, CircleShape))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MonetaTheme.typography.bodyLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                val color = subtitleColor ?: colors.onSurfaceVariant
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                    if (subtitleIcon != null) MtIcon(subtitleIcon, size = 14.dp, tint = color)
                    Text(
                        withCurrencyGlyphs(subtitle),
                        style = MonetaTheme.typography.bodySmall,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            below?.invoke()
        }
        trailing?.invoke()
    }
}

@Composable
private fun ChevronTrailing() {
    MtIcon("chevron_right", tint = MonetaTheme.colors.onSurfaceVariant)
}

/** Current value on the right of a settings row: `label-large` in `primary`, or in `on-surface-variant` when it cannot change. */
@Composable
internal fun CurrencyTrailing(label: String, enabled: Boolean = true) {
    val colors = MonetaTheme.colors
    Text(
        withCurrencyGlyphs(label),
        style = MonetaTheme.typography.labelLarge,
        color = if (enabled) colors.primary else colors.onSurfaceVariant,
        maxLines = 1,
    )
}
