package app.moneta.feature.budget.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
private fun cardText(weight: FontWeight = FontWeight.Normal): TextStyle =
    MonetaTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = weight, fontFeatureSettings = "tnum")

/** The big figure under the header. */
@Composable
internal fun CardAmount(amount: Money) {
    Text(
        withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
        Modifier.padding(start = CardSide, end = CardSide, bottom = 8.dp),
        style = MonetaTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        color = if (amount.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else MonetaTheme.colors.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
internal fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .padding(start = CardSide, end = CardSide, bottom = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MonetaTheme.colors.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        content = content,
    )
}

/** «Label … amount»; the label wraps between words, the amount never does. */
@Composable
internal fun CardLine(
    label: String,
    amount: String,
    color: Color = Color.Unspecified,
    caption: String? = null,
    total: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MonetaTheme.colors
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Column(Modifier.fillMaxWidth().then(click).padding(vertical = 3.dp)) {
        val style = cardText(if (total) FontWeight.SemiBold else FontWeight.Normal)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(withCurrencyGlyphs(label), Modifier.weight(1f), style = style, color = colors.onSurface)
            Text(
                withCurrencyGlyphs(amount),
                style = style,
                color = if (color == Color.Unspecified) colors.onSurface else color,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (caption != null) Text(withCurrencyGlyphs(caption), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun CardAction(icon: String, text: String, amount: String? = null, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = denseHeight(32.dp))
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

@Composable
internal fun CardTitle(text: String) {
    Text(
        withCurrencyGlyphs(text),
        Modifier.padding(start = CardSide, end = CardSide, top = 10.dp, bottom = 4.dp),
        style = MonetaTheme.typography.labelMedium,
        color = MonetaTheme.colors.onSurfaceVariant,
    )
}

@Composable
internal fun CardTitle(text: String, action: String, actionHint: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = CardSide), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { CardTitle(text) }
        Text(
            action,
            Modifier.clickable(onClickLabel = actionHint, role = Role.Button, onClick = onAction)
                .heightIn(min = denseHeight(24.dp))
                .padding(top = 10.dp, bottom = 4.dp),
            style = MonetaTheme.typography.labelMedium,
            color = MonetaTheme.colors.primary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun CardNote(text: String) {
    Text(
        withCurrencyGlyphs(text),
        Modifier.padding(start = CardSide, end = CardSide, top = 4.dp, bottom = 8.dp),
        style = MonetaTheme.typography.bodySmall,
        color = MonetaTheme.colors.onSurfaceVariant,
    )
}

@Composable
internal fun CardWarning(text: String) {
    val colors = MonetaTheme.colors
    Text(
        withCurrencyGlyphs(text),
        Modifier.fillMaxWidth()
            .padding(start = CardSide, end = CardSide, bottom = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.errorContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MonetaTheme.typography.bodySmall,
        color = colors.onErrorContainer,
    )
}

/** An operation or an awaited one: date, what it is, amount. */
@Composable
internal fun CardOperation(date: String, title: String, amount: String, color: Color = Color.Unspecified, onClick: (() -> Unit)? = null) {
    val colors = MonetaTheme.colors
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(
        Modifier.fillMaxWidth().then(click).padding(horizontal = CardSide, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(date, Modifier.width(46.dp), style = cardText(), color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        Text(
            withCurrencyGlyphs(title),
            Modifier.weight(1f),
            style = cardText(),
            color = if (color == Color.Unspecified) colors.onSurface else color,
        )
        Text(
            withCurrencyGlyphs(amount),
            style = cardText(),
            color = if (color == Color.Unspecified) colors.onSurface else color,
            maxLines = 1,
            softWrap = false,
        )
    }
}
