package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.Elevation
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes

/** An item of the FAB menu: [icon] is a Material Symbols name, [danger] paints the text and icon with `error`. */
class FabMenuItem(
    val text: String,
    val icon: String,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Small FAB 40x40 with `primaryContainer`: the «⋮» of [MtFabStack]; built like [MtFab].
 */
@Composable
fun MtSmallFab(
    icon: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(40.dp)
            .shadow(Elevation.level3, MtShapes.md)
            .clip(MtShapes.md)
            .background(MonetaTheme.colors.primaryContainer)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = contentDescription, tint = MonetaTheme.colors.onPrimaryContainer)
    }
}

/**
 * Template 2: FAB `+` that opens a column of [items] with «×» below; no scrim, a touch outside closes the menu.
 * The «back» press is handled by the screen, not here. Place it in the screen `Box`.
 * On a wide window it is the «Добавить» button at the top right, with [items] in [MtAnchoredMenu].
 */
@Composable
fun BoxScope.MtFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    items: List<FabMenuItem>,
    modifier: Modifier = Modifier,
    icon: String = "add",
    contentDescription: String = "Добавить",
) {
    if (isWideLayout()) {
        var anchor by remember { mutableStateOf(Rect.Zero) }
        // In the middle of the 64 high header of the screen.
        WideButton(
            contentDescription,
            onClick = { onExpandedChange(!expanded) },
            modifier = modifier
                .align(Alignment.TopEnd)
                .padding(top = (64.dp - denseHeight(34.dp)) / 2, end = 18.dp)
                .menuAnchor { anchor = it },
            icon = icon,
        )
        if (expanded) MtAnchoredMenu(anchor, items.asMenu(), { onExpandedChange(false) })
        return
    }
    if (expanded) DismissLayer { onExpandedChange(false) }
    Column(
        modifier.align(Alignment.BottomEnd).padding(16.dp),
        horizontalAlignment = Alignment.End,
    ) {
        if (expanded) {
            FabMenuColumn(items, onExpandedChange)
            FabMenuClose(Modifier.padding(top = 12.dp)) { onExpandedChange(false) }
        } else {
            MtFab(onClick = { onExpandedChange(true) }, contentDescription = contentDescription, icon = icon)
        }
    }
}

/**
 * Template 3: extended main FAB [mainText] with the small «⋮» FAB above it, which opens the menu of [items]
 * (without items there is no small FAB). The main action also collapses the menu. Place it in the screen `Box`.
 * On a wide window it is a bar at the bottom: the main button and «⋮».
 */
@Composable
fun BoxScope.MtFabStack(
    mainText: String,
    mainIcon: String,
    onMain: () -> Unit,
    items: List<FabMenuItem>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val open = expanded && items.isNotEmpty()
    if (isWideLayout()) {
        val colors = MonetaTheme.colors
        Column(
            modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(colors.surfaceContainerLow)
                // What scrolls under the bar must not take its clicks.
                .pointerInput(Unit) { detectTapGestures() },
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WideButton(
                    mainText,
                    onClick = {
                        if (open) onExpandedChange(false)
                        onMain()
                    },
                    icon = mainIcon,
                )
                if (items.isNotEmpty()) MoreButton(items, open, onExpandedChange)
            }
        }
        return
    }
    if (open) DismissLayer { onExpandedChange(false) }
    Column(
        modifier.align(Alignment.BottomEnd).padding(16.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (open) FabMenuColumn(items, onExpandedChange)
        if (items.isNotEmpty()) {
            MtSmallFab(
                icon = if (open) "close" else "more_vert",
                contentDescription = if (open) "Закрыть" else "Ещё действия",
                onClick = { onExpandedChange(!open) },
            )
        }
        MtExtendedFab(
            text = mainText,
            onClick = {
                if (open) onExpandedChange(false)
                onMain()
            },
            icon = mainIcon,
        )
    }
}

@Composable
private fun BoxScope.DismissLayer(onDismiss: () -> Unit) {
    Box(
        Modifier
            .matchParentSize()
            .semantics { contentDescription = "Закрыть меню" }
            .clickable(indication = null, interactionSource = null, onClick = onDismiss),
    )
}

@Composable
private fun FabMenuColumn(items: List<FabMenuItem>, onExpandedChange: (Boolean) -> Unit) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            FabMenuItemButton(item) {
                onExpandedChange(false)
                item.onClick()
            }
        }
    }
}

@Composable
private fun FabMenuItemButton(item: FabMenuItem, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val content = if (item.danger) colors.error else colors.onPrimaryContainer
    Row(
        Modifier
            .height(56.dp)
            .shadow(Elevation.level3, MtShapes.full)
            .clip(MtShapes.full)
            .background(colors.primaryContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 20.dp, end = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(item.icon, tint = content)
        Text(
            item.text,
            style = MonetaTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
private fun FabMenuClose(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(56.dp)
            .shadow(Elevation.level3, MtShapes.full)
            .clip(MtShapes.full)
            .background(MonetaTheme.colors.primary)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon("close", contentDescription = "Закрыть", tint = MonetaTheme.colors.onPrimary)
    }
}
