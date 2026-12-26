package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** The header of a section: whoever opened the section draws it, the section gives its actions. */
typealias MtSectionHeaderSlot = @Composable (actions: @Composable RowScope.() -> Unit) -> Unit

/** The title line of a section of a wide window: «назад», the title, [middle] in the free space, [actions] at the end. */
@Composable
fun MtSectionHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    middle: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 13.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) WideIconButton("arrow_back", "Назад", onBack)
        Text(
            title,
            style = MonetaTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
            color = MonetaTheme.colors.onSurface,
            maxLines = 1,
        )
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = middle,
        )
        actions()
    }
}

/** The tabs of a section in one line, scrolled sideways when they do not fit. */
@Composable
fun MtTabStrip(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(
        modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            Row(
                Modifier
                    .height(denseHeight(30.dp))
                    .clip(MtShapes.sm)
                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    option,
                    style = MonetaTheme.typography.labelLarge,
                    color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A line of a list of settings: the name with an explanation under it, the control at the end, a rule below. */
@Composable
fun MtSettingLine(title: String, subtitle: String?, subtitleColor: Color? = null, trailing: @Composable () -> Unit = {}) {
    val colors = MonetaTheme.colors
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    withCurrencyGlyphs(title),
                    style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                )
                if (subtitle != null) {
                    Text(
                        withCurrencyGlyphs(subtitle),
                        style = MonetaTheme.typography.bodySmall,
                        color = subtitleColor ?: colors.onSurfaceVariant,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing()
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

/** A section with nothing in it yet: what it is for and, if there is one, the way to begin. */
@Composable
fun MtSectionEmpty(icon: String, title: String, text: String, action: (@Composable () -> Unit)? = null) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MtIcon(icon, size = 40.dp, tint = colors.onSurfaceVariant)
        Text(title, style = MonetaTheme.typography.titleMedium, color = colors.onSurface, textAlign = TextAlign.Center)
        Text(
            withCurrencyGlyphs(text),
            modifier = Modifier.widthIn(max = 360.dp),
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}
