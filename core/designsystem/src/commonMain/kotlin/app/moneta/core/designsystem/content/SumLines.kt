package app.moneta.core.designsystem.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** A line of what a figure is made of; [color] — of the amount. */
data class SumLine(val label: String, val amount: String, val caption: String? = null, val color: Color = Color.Unspecified)

@Composable
fun SumLinesContent(lines: List<SumLine>, total: SumLine?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        lines.forEach { Line(it, FontWeight.Normal) }
        if (total != null) {
            Box(
                Modifier.padding(top = Spacing.space1, bottom = Spacing.space2).fillMaxWidth().height(1.dp)
                    .background(MonetaTheme.colors.outlineVariant),
            )
            Line(total, FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Line(line: SumLine, weight: FontWeight) {
    val colors = MonetaTheme.colors
    val style = MonetaTheme.roles.body.copy(fontWeight = weight, fontFeatureSettings = "tnum")
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(withCurrencyGlyphs(line.label), style = style, color = colors.onSurface)
            line.caption?.let {
                Text(withCurrencyGlyphs(it), style = MonetaTheme.roles.sub, color = colors.onSurfaceVariant)
            }
        }
        Text(
            withCurrencyGlyphs(line.amount),
            style = style,
            color = line.color.takeOrElse { colors.onSurface },
            maxLines = 1,
            softWrap = false,
        )
    }
}
