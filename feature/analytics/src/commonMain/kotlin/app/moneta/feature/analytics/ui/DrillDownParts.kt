package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.RowAvatar
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** A chosen filter of «Операции» (`mt-chip--sm mt-chip--selected` with «×»): the whole chip removes it. */
@Composable
internal fun RemovableChip(label: String, onRemove: () -> Unit, modifier: Modifier = Modifier, avatar: RowAvatar? = null) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .height(28.dp)
            .clip(MtShapes.sm)
            .background(colors.secondaryContainer)
            .border(1.dp, colors.secondaryContainer, MtShapes.sm)
            .clickable(role = Role.Button, onClickLabel = "Снять фильтр", onClick = onRemove)
            .padding(start = if (avatar != null) 4.dp else 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (avatar != null) 4.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (avatar != null) CategoryAvatar(avatar.icon, avatar.color, size = 20.dp, iconSize = 14.dp)
        Text(
            label,
            style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = colors.onSecondaryContainer,
            maxLines = 1,
        )
        MtIcon("close", size = 16.dp, tint = colors.onSecondaryContainer, contentDescription = "Убрать")
    }
}

/** A block of a report: `surface-container-low`, `radius-lg`, padding 12/16, `title-small` [title]. */
@Composable
internal fun ReportSection(
    title: String,
    modifier: Modifier = Modifier,
    spacing: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(MonetaTheme.colors.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        Text(title, style = MonetaTheme.typography.titleSmall, color = MonetaTheme.colors.onSurface)
        content()
    }
}

/** Grey label of a row (`mt-label-budget`): «регулярная» with its icon, «новое место». */
@Composable
internal fun MarkLabel(text: String, modifier: Modifier = Modifier, icon: String? = null) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .height(18.dp)
            .clip(MtShapes.xs)
            .background(colors.surfaceContainerHigh)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) MtIcon(icon, size = 12.dp, tint = colors.onSurfaceVariant)
        Text(
            text,
            style = MonetaTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** A number with ֏ in tabular digits that never wraps. */
@Composable
internal fun NumberText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MonetaTheme.typography.bodyMedium,
    color: Color = MonetaTheme.colors.onSurface,
    bold: Boolean = false,
) {
    Text(
        withCurrencyGlyphs(text),
        modifier = modifier,
        style = style.copy(fontFeatureSettings = "tnum", fontWeight = if (bold) FontWeight.SemiBold else style.fontWeight),
        color = color,
        maxLines = 1,
        softWrap = false,
    )
}

