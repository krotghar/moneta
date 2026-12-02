package app.moneytracker.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing

/**
 * Switch of 2–4 mutually exclusive options, e.g. «Расход / Доход / Перевод». 32 high — more compact than
 * the M3 default so it does not take space from the entry. Labels are one word; with longer ones («Среднее 3 мес.»)
 * [showCheck] = false drops the check mark of the selected option, as the analytics segments on the canvas.
 */
@Composable
fun MtSegmentedButton(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showCheck: Boolean = true,
) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(MtShapes.full)
            .border(1.dp, colors.outline, MtShapes.full)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, label ->
            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outline))
            val selected = index == selectedIndex
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(index) })
                    .padding(horizontal = Spacing.space2),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space1, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val content = if (selected) colors.onSecondaryContainer else colors.onSurface
                if (selected && showCheck) MtIcon("check", size = 16.dp, tint = content)
                Text(
                    label,
                    style = MoneyTrackerTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Item of [MtNavigationBar]: label and a Material Symbols icon name (filled when selected). */
data class NavItem(val label: String, val icon: String)

/** Bottom navigation of the four sections; the active one gets a 64×32 indicator and a filled icon. */
@Composable
fun MtNavigationBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MoneyTrackerTheme.colors.surfaceContainer)
            .windowInsetsPadding(windowInsets)
            .height(80.dp)
            .padding(top = Spacing.space3, bottom = Spacing.space4)
            .selectableGroup(),
    ) {
        items.forEachIndexed { index, item ->
            NavBarItem(item, index == selectedIndex, onClick = { onSelect(index) })
        }
    }
}

@Composable
private fun RowScope.NavBarItem(item: NavItem, selected: Boolean, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Column(
        Modifier
            .weight(1f)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Box(
            Modifier
                .size(width = 64.dp, height = 32.dp)
                .clip(MtShapes.full)
                .background(if (selected) colors.secondaryContainer else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            MtIcon(
                item.icon,
                filled = selected,
                tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
        Text(
            item.label,
            style = MoneyTrackerTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
