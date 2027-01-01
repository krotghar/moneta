package app.moneta.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.Elevation
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing

enum class ButtonVariant {
    /** One main action per screen: «Сохранить». */
    Filled,

    /** Second by importance: «Ещё одну». */
    Tonal,
    Outlined,

    /** «Отмена» is always text. */
    Text,

    /** «Провести» on a planned recurring operation only — the one place where apricot fills a button. */
    Planned,
}

internal val ButtonHeight = 40.dp

/** M3 button: 40 high, label a verb with a capital letter and no full stop; [icon] is a Material Symbols name.
 * [contentColor] recolours the text and icon of the Text and Outlined variants, e.g. `error` for «Удалить». */
@Composable
fun MtButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Filled,
    icon: String? = null,
    enabled: Boolean = true,
    contentColor: Color = Color.Unspecified,
    /** The line of the Outlined variant; `outline` by default. */
    borderColor: Color = Color.Unspecified,
) {
    val colors = MonetaTheme.colors
    val (container, defaultContent) = when (variant) {
        ButtonVariant.Filled -> colors.primary to colors.onPrimary
        ButtonVariant.Tonal -> colors.secondaryContainer to colors.onSecondaryContainer
        ButtonVariant.Outlined, ButtonVariant.Text -> Color.Transparent to colors.primary
        ButtonVariant.Planned -> MonetaTheme.extendedColors.planned to MonetaTheme.extendedColors.onPlanned
    }
    val content = if (contentColor != Color.Unspecified && (variant == ButtonVariant.Text || variant == ButtonVariant.Outlined)) contentColor else defaultContent
    val horizontal = when (variant) {
        ButtonVariant.Text -> Spacing.space3
        ButtonVariant.Planned -> 14.dp
        else -> Spacing.space6
    }
    val height = if (variant == ButtonVariant.Planned) 32.dp else ButtonHeight
    Button(
        onClick = onClick,
        modifier = modifier.height(height).defaultMinSize(minWidth = 1.dp, minHeight = height),
        enabled = enabled,
        shape = MtShapes.full,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = if (container == Color.Transparent) Color.Transparent else colors.onSurface.copy(alpha = 0.12f),
            disabledContentColor = colors.onSurface.copy(alpha = 0.38f),
        ),
        border = if (variant == ButtonVariant.Outlined) {
            BorderStroke(1.dp, if (enabled) borderColor.takeOrElse { colors.outline } else colors.onSurface.copy(alpha = 0.12f))
        } else {
            null
        },
        contentPadding = PaddingValues(horizontal = horizontal),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) MtIcon(icon, size = 18.dp)
            Text(text, style = MonetaTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * FAB `+`: opens quick entry on the feed and budget screens.
 *
 * Built like the M3 `IconButton` of the screen headers: one `Modifier.clickable(role = Button)` node with the
 * described icon inside, not on the M3 `FloatingActionButton`, whose click did not reach the macOS accessibility tree.
 *
 * On a wide window there are no floating buttons: the same place gets a flat button with [contentDescription] as its text.
 */
@Composable
fun MtFab(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    icon: String = "add",
) {
    if (isWideLayout()) {
        WideButton(contentDescription, onClick, modifier, icon = icon)
        return
    }
    Box(
        modifier
            .size(56.dp)
            .shadow(Elevation.level3, MtShapes.lg)
            .clip(MtShapes.lg)
            .background(MonetaTheme.colors.primary)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = contentDescription, tint = MonetaTheme.colors.onPrimary)
    }
}

/** Template 1: extended FAB with a verb («Изменить», «Сохранить»…); built like [MtFab]. */
@Composable
fun MtExtendedFab(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String = "add",
) {
    if (isWideLayout()) {
        WideButton(text, onClick, modifier, icon = icon)
        return
    }
    Row(
        modifier
            .height(56.dp)
            .shadow(Elevation.level3, MtShapes.lg)
            .clip(MtShapes.lg)
            .background(MonetaTheme.colors.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = Spacing.space4, end = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, tint = MonetaTheme.colors.onPrimary)
        Text(text, style = MonetaTheme.typography.labelLarge, color = MonetaTheme.colors.onPrimary)
    }
}
