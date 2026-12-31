package app.moneta.core.designsystem.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.component.sign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.money.Money

/** A payment that is not posted yet; [late] — it is overdue. */
data class PlannedRowUiContent(
    val title: String,
    val subtitle: String,
    val icon: String,
    val badge: String,
    val late: Boolean,
    val amount: Money,
    val amountKind: AmountKind,
)

fun PlannedRowUi.content() = PlannedRowUiContent(title, subtitle, icon, badge, overdue, amount, amountKind)

@Composable
fun PlannedAvatar(icon: String) {
    val look = rowLook()
    val planned = MonetaTheme.extendedColors.planned
    val circle = if (look.plannedDashed) {
        Modifier.dashedBorder(1.5.dp, planned, MtShapes.full)
    } else {
        Modifier.background(planned.copy(alpha = PLANNED_FILL), MtShapes.full)
    }
    Box(Modifier.size(look.avatar).then(circle), contentAlignment = Alignment.Center) {
        MtIcon(icon, size = look.avatarIcon, tint = planned)
    }
}

@Composable
fun DueBadge(text: String, late: Boolean, modifier: Modifier = Modifier) {
    val extended = MonetaTheme.extendedColors
    val container = if (late) MonetaTheme.colors.errorContainer else extended.plannedContainer
    val content = if (late) MonetaTheme.colors.onErrorContainer else extended.onPlannedContainer
    Row(
        modifier
            .heightIn(min = 20.dp)
            .clip(rowLook().badgeShape)
            .background(container)
            .padding(start = Spacing.space1, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(MtIcons.PLANNED, size = 14.dp, tint = content)
        Text(text, style = MonetaTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp), color = content, maxLines = 1)
    }
}

@Composable
fun PlannedRowContent(row: PlannedRowUiContent, stacked: Boolean, modifier: Modifier = Modifier, showAvatar: Boolean = !stacked) {
    MoneyRowContent(
        title = row.title,
        amount = formatAmount(row.amount, row.amountKind.sign(row.amount)),
        stacked = stacked,
        modifier = modifier,
        avatar = if (showAvatar) ({ PlannedAvatar(row.icon) }) else null,
        subtitle = {
            DueBadge(row.badge, row.late)
            if (row.subtitle.isNotEmpty()) RowSubtitleText(row.subtitle, stacked, if (stacked) Modifier else Modifier.weight(1f, fill = false))
        },
        amountColor = MonetaTheme.extendedColors.planned,
    )
}

private const val PLANNED_FILL = 0.14f
