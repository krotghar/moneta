package app.moneta.core.designsystem.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** «Найдено N» and the sums of what was found. */
@Composable
fun FoundContent(title: String, amounts: String?, stacked: Boolean, modifier: Modifier = Modifier) {
    val color = MonetaTheme.colors.onSurface
    val style = MonetaTheme.roles.body.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    if (stacked) {
        Column(modifier.fillMaxWidth()) {
            Text(title, style = style, color = color)
            if (amounts != null) Text(withCurrencyGlyphs(amounts), style = style, color = color)
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            Text(title, Modifier.weight(1f).alignByBaseline(), style = style, color = color)
            if (amounts != null) {
                Text(withCurrencyGlyphs(amounts), Modifier.alignByBaseline(), style = style, color = color, maxLines = 1, softWrap = false)
            }
        }
    }
}
