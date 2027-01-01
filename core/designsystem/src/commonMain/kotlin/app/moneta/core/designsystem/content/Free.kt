package app.moneta.core.designsystem.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money

private const val FREE_LABEL = "Свободно для распределения"
private const val OVER_ALLOCATED_LABEL = "Распределено больше, чем есть"

/** What the card is called; below zero it says what is wrong. */
fun freeLabel(amount: Money): String = if (amount.amountMinor < 0) OVER_ALLOCATED_LABEL else FREE_LABEL

/** The card of the free money by its sign: the container and what is drawn on it. */
@Composable
fun freeColors(amount: Money): Pair<Color, Color> {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    return when {
        amount.amountMinor > 0 -> extended.budgetOkContainer to extended.onBudgetOkContainer
        amount.amountMinor == 0L -> colors.surfaceContainerLow to colors.onSurface
        else -> colors.errorContainer to colors.onErrorContainer
    }
}

/** The inside of that card; without [onAmount] the figure opens nothing and has no arrow. */
@Composable
fun FreeContent(
    amount: Money,
    stacked: Boolean,
    onAmount: (() -> Unit)?,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val roles = MonetaTheme.roles
    val content = freeColors(amount).second
    val figure = formatAmount(amount, AmountSign.Auto)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Text(
            freeLabel(amount),
            style = roles.small.copy(fontWeight = FontWeight.Medium),
            color = content,
        )
        Row(
            if (onAmount == null) Modifier else Modifier.clip(MtShapes.xs).clickable(role = Role.Button, onClick = onAmount),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f, fill = false)) {
                if (stacked) {
                    StackedAmount(figure, roles.hero, content)
                } else {
                    Text(withCurrencyGlyphs(figure), style = roles.hero, color = content, maxLines = 1, softWrap = false)
                }
            }
            if (onAmount != null) MtIcon("chevron_right", size = 20.dp, tint = content)
        }
        if (action != null) Box(Modifier.padding(top = Spacing.space2)) { action() }
    }
}
