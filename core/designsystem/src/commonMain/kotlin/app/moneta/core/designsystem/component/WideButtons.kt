package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes

/** [Planned] — an action on a planned operation; [PlannedFilled] — the main one on its card. */
enum class WideButtonStyle { Primary, Outlined, Text, Planned, PlannedFilled }

/**
 * Button of the wide layout, 34 high (44 under a finger). The M3 button reserves 48 around itself, which the dense
 * footers and headers have no room for. Takes Enter itself, as any clickable.
 */
@Composable
fun WideButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: WideButtonStyle = WideButtonStyle.Primary,
    icon: String? = null,
    keyHint: String? = null,
    enabled: Boolean = true,
    padding: Dp = 14.dp,
) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val content = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        style == WideButtonStyle.Primary -> colors.onPrimary
        style == WideButtonStyle.Planned -> extended.onPlannedContainer
        style == WideButtonStyle.PlannedFilled -> extended.onPlanned
        else -> colors.onSurface
    }
    val container = when {
        style == WideButtonStyle.Outlined || style == WideButtonStyle.Text -> Color.Transparent
        !enabled -> colors.onSurface.copy(alpha = 0.12f)
        style == WideButtonStyle.Planned -> extended.plannedContainer
        style == WideButtonStyle.PlannedFilled -> extended.planned
        else -> colors.primary
    }
    val outline = when {
        focused -> Modifier.border(2.dp, if (style == WideButtonStyle.Primary) colors.onSurface else colors.primary, MtShapes.full)
        style == WideButtonStyle.Outlined -> Modifier.border(1.dp, colors.outlineVariant, MtShapes.full)
        else -> Modifier
    }
    Row(
        modifier
            .height(denseHeight(34.dp))
            .clip(MtShapes.full)
            .background(container)
            .then(outline)
            .mtFormButton(onClick)
            .clickable(interactionSource = interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = padding),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) MtIcon(icon, size = 18.dp, tint = content)
        Text(
            text,
            style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
            color = content,
            maxLines = 1,
        )
        if (keyHint != null && !LocalTouchInput.current) KeyHint(keyHint, content)
    }
}

/** Square icon button of card headers: 32, 44 under a finger. */
@Composable
fun WideIconButton(icon: String, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val side = denseHeight(32.dp)
    Box(
        modifier
            .size(side)
            .clip(MtShapes.sm)
            .then(if (enabled) Modifier.mtFormButton(onClick) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val tint = MonetaTheme.colors.onSurfaceVariant
        MtIcon(icon, contentDescription = contentDescription, size = 20.dp, tint = if (enabled) tint else tint.copy(alpha = DISABLED_ICON))
    }
}

/** A key name on a button, `kbd` of the mockup. */
@Composable
internal fun KeyHint(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .clip(MtShapes.xs)
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 5.dp),
        style = MonetaTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
        color = color,
        maxLines = 1,
    )
}

private const val DISABLED_ICON = 0.38f
