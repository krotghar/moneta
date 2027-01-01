package app.moneta.core.designsystem.content

import app.moneta.core.designsystem.format.AmountSign
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.component.color
import app.moneta.core.designsystem.component.sign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.money.Money

/** What an operation is besides an ordinary one, marked with a sign before its subtitle. */
enum class OperationMark { Refund, Recurring }

/** An operation as a row shows it; [second] is the line under the amount, [alert] takes its place. */
data class OperationRowUi(
    val title: String,
    val subtitle: String,
    val avatar: OperationAvatar,
    val amount: Money,
    val amountKind: AmountKind,
    val mark: OperationMark? = null,
    val second: String? = null,
    val tags: List<TagLabel> = emptyList(),
    val reconciled: Boolean = false,
    val alert: String? = null,
    val todo: String? = null,
)

/**
 * The line under the sum of a row: [exact] — what left or came to the account of a purchase in another currency, else
 * about how much the sum of a foreign account is in the main one.
 */
fun secondSum(amount: Money, exact: Boolean): String =
    "${if (exact) "\u2192" else "\u2248"}\u00A0${formatAmount(amount, AmountSign.Auto, wholeUnits = !exact)}"

private val systemSigns = setOf(MtIcons.DEBT, MtIcons.UNCATEGORIZED)

/** The round sign of a row; a transfer, a debt and spending without a category are grey. */
@Composable
fun RowAvatar(avatar: OperationAvatar) {
    val look = rowLook()
    val colors = MonetaTheme.colors
    val icon = when (avatar) {
        is OperationAvatar.Category -> avatar.icon
        OperationAvatar.Transfer -> MtIcons.TRANSFER
    }
    if (avatar is OperationAvatar.Category && !(avatar.color == CategoryColor.Graphite && avatar.icon in systemSigns)) {
        CategoryAvatar(icon, avatar.color, size = look.avatar, iconSize = look.avatarIcon)
    } else {
        Box(
            Modifier.size(look.avatar).clip(MtShapes.full).background(colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { MtIcon(icon, size = look.avatarIcon, tint = colors.onSurfaceVariant) }
    }
}

@Composable
fun OperationRowContent(row: OperationRowUi, stacked: Boolean, modifier: Modifier = Modifier, showAvatar: Boolean = !stacked) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val markSize = if (stacked) 22.dp else 14.dp
    MoneyRowContent(
        title = row.title,
        amount = formatAmount(row.amount, row.amountKind.sign(row.amount)),
        stacked = stacked,
        modifier = modifier,
        avatar = if (showAvatar) ({ RowAvatar(row.avatar) }) else null,
        subtitle = {
            if (row.todo != null) TodoBadge(row.todo)
            when (row.mark) {
                OperationMark.Refund -> MtIcon(MtIcons.REFUND, size = markSize, tint = colors.onSurfaceVariant, contentDescription = "Возврат")
                OperationMark.Recurring -> MtIcon(MtIcons.PLANNED, size = markSize, tint = colors.onSurfaceVariant, contentDescription = "Регулярная")
                null -> Unit
            }
            if (row.subtitle.isNotEmpty()) RowSubtitleText(row.subtitle, stacked, if (stacked) Modifier else Modifier.weight(1f, fill = false))
            if (row.reconciled) {
                MtIcon(MtIcons.POSTED, size = markSize, tint = extended.amountIncome, contentDescription = "Сверено с выпиской")
            }
        },
        under = if (row.tags.isEmpty()) null else ({ Tags(row.tags) }),
        amountColor = row.amountKind.color(row.amount),
        second = row.alert ?: row.second,
        secondColor = if (row.alert != null) extended.budgetOver else colors.onSurfaceVariant,
    )
}

/** A small outlined badge in front of the subtitle of an operation that waits for something. */
@Composable
private fun TodoBadge(text: String) {
    val warn = MonetaTheme.extendedColors.budgetWarn
    Box(Modifier.border(1.dp, warn, rowLook().todoShape).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MonetaTheme.typography.labelSmall, color = warn, maxLines = 1)
    }
}

@Composable
private fun Tags(tags: List<TagLabel>) {
    val look = rowLook()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        tags.forEach { tag ->
            val tint = MonetaTheme.extendedColors.tag(tag.color)
            val frame = if (look.tagFilled) {
                Modifier.background(tint.copy(alpha = TAG_FILL), look.tagShape).padding(horizontal = Spacing.space2)
            } else {
                Modifier.border(1.dp, tint, look.tagShape).padding(horizontal = 6.dp)
            }
            Box(Modifier.heightIn(min = 20.dp).then(frame), contentAlignment = Alignment.Center) {
                Text(tag.name, style = MonetaTheme.roles.sub.copy(fontWeight = FontWeight.Medium), color = tint, maxLines = 1)
            }
        }
    }
}

private const val TAG_FILL = 0.14f
