package app.moneta.feature.debts

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.debts.logic.DebtRowUi

/** 48 dp icon button of a screen header. */
@Composable
internal fun HeaderIconButton(icon: String, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        MtIcon(icon, contentDescription = description, tint = MonetaTheme.colors.onSurface)
    }
}

/** Tonal plate with an `info` icon. */
@Composable
internal fun InfoPlate(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.md)
            .background(MonetaTheme.colors.surfaceContainerHigh)
            .padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.Top,
    ) {
        MtIcon("info", size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        Text(text, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
    }
}

/** Round avatar with the first letter of the name in the person's colour. */
@Composable
internal fun PersonAvatar(initial: String, color: CategoryColor, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(MtShapes.full).background(MonetaTheme.extendedColors.categoryCircle(color)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, style = MonetaTheme.typography.titleMedium, color = MonetaTheme.extendedColors.categoryLetter(color, MonetaTheme.colors.onSurface))
    }
}

/** A person of the list: avatar, name, the line under it and the saldo on the right. */
@Composable
internal fun DebtPersonRow(row: DebtRowUi, onClick: () -> Unit, selected: Boolean? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(if (selected == true) MonetaTheme.colors.secondaryContainer else Color.Transparent)
            // A row of the list beside the detail column is a choice: TalkBack reads which person is open.
            .then(if (selected == null) Modifier.clickable(onClick = onClick) else Modifier.selectable(selected, onClick = onClick))
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(row.initial, row.color)
        Column(Modifier.weight(1f)) {
            Text(row.name, style = MonetaTheme.typography.bodyLarge, color = MonetaTheme.colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (row.subtitle.isNotEmpty()) {
                Text(row.subtitle, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
            }
        }
        row.amount?.let { Amount(it, AmountKind.Balance) }
    }
}

/** Tonal action of the person card: narrower padding than `MtButton`, so three of them fit in a row of 390 dp. */
@Composable
internal fun ActionButton(text: String, icon: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .height(40.dp)
            .clip(MtShapes.full)
            .background(colors.secondaryContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.onSecondaryContainer)
        Text(text, style = MonetaTheme.typography.labelLarge, color = colors.onSecondaryContainer, maxLines = 1)
    }
}
