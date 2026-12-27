package app.moneta.feature.operations.table.card

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

internal val FieldShape = RoundedCornerShape(6.dp)

@Composable
internal fun cardTextStyle(): TextStyle = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)

/** What stands under the header of a card and scrolls. */
@Composable
internal fun CardBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun CardAmount(text: String, color: Color, note: String?) {
    Column {
        Text(
            withCurrencyGlyphs(text),
            style = MonetaTheme.amountTypography.large.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (note != null) Text(withCurrencyGlyphs(note), style = cardTextStyle(), color = MonetaTheme.colors.onSurfaceVariant)
    }
}

/** A label and its value side by side. */
@Composable
internal fun CardField(label: String, value: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(100.dp), style = cardTextStyle(), color = MonetaTheme.colors.onSurfaceVariant, maxLines = 1)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { value() }
    }
}

/** The value of a [CardField]: [boxed] — changed right here; otherwise plain text, which may still lead to the form. */
@Composable
internal fun CardValue(boxed: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = MonetaTheme.colors
    val box = if (boxed) Modifier.background(colors.surfaceContainerLowest).border(1.dp, colors.outlineVariant, FieldShape) else Modifier
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = denseHeight(30.dp))
            .clip(FieldShape)
            .then(box)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun CardText(text: String, modifier: Modifier = Modifier, color: Color = MonetaTheme.colors.onSurface, maxLines: Int = 1) {
    Text(withCurrencyGlyphs(text), modifier, style = cardTextStyle(), color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MtShapes.md).background(MonetaTheme.colors.surface).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
        content = content,
    )
}

/** A name at the left and an amount at the right. By the baseline: the sign ֏ makes the line of the amount higher. */
@Composable
internal fun CardLine(name: String, amount: String, nameColor: Color, amountColor: Color, strong: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CardText(name, Modifier.weight(1f).alignByBaseline(), nameColor)
        Text(
            withCurrencyGlyphs(amount),
            Modifier.alignByBaseline(),
            style = cardTextStyle().copy(fontFeatureSettings = "tnum", fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal),
            color = amountColor,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CardMeter(share: Float, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Box(modifier.fillMaxWidth().height(4.dp).clip(shape).background(MonetaTheme.colors.surfaceContainerHighest)) {
        Box(Modifier.fillMaxWidth(share).fillMaxHeight().clip(shape).background(color))
    }
}

/** The tonal button of the cards: a long name is cut. */
@Composable
internal fun CardButton(text: String, icon: String, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .height(denseHeight(34.dp))
            .clip(MtShapes.full)
            .background(colors.secondaryContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 18.dp, tint = colors.onSecondaryContainer)
        Text(
            text,
            style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
            color = colors.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun CardCaption(text: String) {
    Text(text, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
}
