package app.moneta.feature.budget.wide

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money

/** Sides of everything in a card. */
internal val CardSide = 16.dp

@Composable
private fun cardText(): TextStyle = MonetaTheme.roles.body.copy(fontFeatureSettings = "tnum")

/** The big figure under the header. */
@Composable
internal fun CardAmount(amount: Money, color: Color) {
    Text(
        withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
        Modifier.padding(start = CardSide, end = CardSide, bottom = 8.dp),
        style = MonetaTheme.roles.hero,
        color = color,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
internal fun CardAction(icon: String, text: String, amount: String? = null, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = denseHeight(34.dp))
            .padding(horizontal = CardSide, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.primary)
        Text(withCurrencyGlyphs(text), Modifier.weight(1f), style = cardText(), color = colors.onSurface)
        if (amount != null) {
            Text(withCurrencyGlyphs(amount), style = cardText(), color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}

/** The title of a list with what can be done with the whole of it. */
@Composable
internal fun CardTitle(text: String, action: String, actionHint: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = CardSide), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { ListHeader(title = text) }
        Text(
            action,
            Modifier.clickable(onClickLabel = actionHint, role = Role.Button, onClick = onAction)
                // The insets of the title, for the two to stand on one line.
                .padding(top = 16.dp, bottom = 4.dp)
                .heightIn(min = denseHeight(20.dp)),
            style = MonetaTheme.roles.small,
            color = MonetaTheme.colors.primary,
            maxLines = 1,
            softWrap = false,
        )
    }
}
