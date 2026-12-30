package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import kotlinx.datetime.YearMonth

/** One filter over a list, a system menu opens from it; [on] — it narrows the list. */
@Composable
fun FilterChip(name: String, value: String, on: Boolean, choices: List<MenuChoice>) {
    MenuAnchor("$name, $value", choices, scrolled = true) {
        Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) { Chip(value, on) }
    }
}

@Composable
private fun Chip(value: String, on: Boolean) {
    val colors = IosTheme.colors
    Row(
        Modifier.clip(CircleShape).background(if (on) colors.tint else colors.fill).heightIn(min = chipHeight()).widthIn(max = if (IosTheme.type.large) LargeChipWidth else ChipWidth).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IosText(value, IosTheme.type.subheadline, if (on) colors.onTint else colors.label, Modifier.weight(1f, fill = false), maxLines = 1)
        SfSymbol("chevron.up.chevron.down", 9f, if (on) colors.onTint else colors.secondary, bold = true)
    }
}

private val ChipWidth = 230.dp
private val LargeChipWidth = 320.dp

@Composable
fun chipHeight() = if (IosTheme.type.large) 44.dp else 34.dp
