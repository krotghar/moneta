package app.moneta.core.designsystem.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/**
 * The inside of a plate that leads to something to fix. [singleLine] — the text gets smaller instead of wrapping;
 * with [stacked], or when it does not fit even so, it wraps.
 */
@Composable
fun AlertContent(
    text: String,
    icon: String,
    iconTint: Color,
    stacked: Boolean,
    singleLine: Boolean,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    color: Color = MonetaTheme.colors.onSurface,
    /** What stands at the end instead of the arrow; with [stacked] it goes under the text. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val style = MonetaTheme.roles.body.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 20.dp, tint = iconTint)
        Column(Modifier.weight(1f)) {
            var cut by remember(text) { mutableStateOf(false) }
            if (singleLine && !stacked && !cut) {
                BasicText(
                    withCurrencyGlyphs(text),
                    style = style.copy(color = color),
                    maxLines = 1,
                    softWrap = false,
                    onTextLayout = { if (it.didOverflowWidth) cut = true },
                    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
                )
            } else {
                Text(withCurrencyGlyphs(text), style = style, color = color)
            }
            if (subtitle != null) Text(withCurrencyGlyphs(subtitle), style = MonetaTheme.typography.bodySmall, color = color)
            if (stacked) trailing?.invoke()
        }
        if (trailing == null) {
            MtIcon("chevron_right", size = 20.dp, tint = color)
        } else if (!stacked) {
            trailing()
        }
    }
}
