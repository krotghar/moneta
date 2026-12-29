package app.moneta.feature.operations.ios

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.theme.CategoryColor
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height

/** A line of the lists the entry opens: categories, payees, tags. */
internal sealed interface PickItem : LinkedItem {
    data class Header(override val key: String, val title: String) : PickItem {
        override val height = 51f
    }

    data class Gap(override val key: String) : PickItem {
        override val height = 16f
    }

    data class Row(
        override val key: String,
        val title: String,
        val place: RowPlace,
        val symbol: String? = null,
        val color: CategoryColor = CategoryColor.Graphite,
        val subtitle: String = "",
        val value: String = "",
        val negative: Boolean = false,
        /** The place of the mark is kept, so the values stand in one column. */
        val checkable: Boolean = true,
        val checked: Boolean = false,
        val accent: Boolean = false,
        val menu: List<RowAction> = emptyList(),
        val onPick: () -> Unit,
    ) : PickItem {
        override val height = 52f
    }
}

@Composable
internal fun PickList(link: ScrollLink, items: List<PickItem>, emptyTitle: String) {
    LinkedList(link, items, menu = { (it as? PickItem.Row)?.menu.orEmpty() }) {
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is PickItem.Header -> GroupHeader(item.title, null)
                is PickItem.Gap -> Spacer(Modifier.height(16.dp))
                is PickItem.Row -> PickRow(item)
            }
        }
        if (items.isEmpty()) item(key = "empty") { EmptyNote("magnifyingglass", emptyTitle) }
    }
}

@Composable
private fun PickRow(item: PickItem.Row) {
    val colors = IosTheme.colors
    val large = IosTheme.type.large
    GroupCell(item.place, separatorInset = if (item.symbol != null) IosMetrics.TextInset else IosMetrics.Margin) {
        val spoken = listOf(item.title, item.subtitle, spokenAmount(item.value), if (item.checked) "выбрано" else "").filter { it.isNotEmpty() }.joinToString(", ")
        PressableRow(item.onPick, Modifier.spokenRow(spoken, item.menu, onClick = item.onPick)) {
            item.symbol?.let { RowAvatar(it, colors.category(item.color)) }
            Column(Modifier.weight(1f)) {
                IosText(item.title, IosTheme.type.body, if (item.accent) colors.tint else colors.label)
                if (item.subtitle.isNotEmpty()) IosText(item.subtitle, IosTheme.type.subheadline, colors.secondary)
                if (large) PickValue(item)
            }
            if (!large) PickValue(item)
            if (item.checkable) SfSymbol("checkmark", 15f, if (item.checked) colors.tint else Color.Transparent, bold = true)
        }
    }
}

@Composable
private fun PickValue(item: PickItem.Row) {
    if (item.value.isNotEmpty()) {
        IosText(item.value, IosTheme.type.body.tabular(), if (item.negative) IosTheme.colors.red else IosTheme.colors.secondary, maxLines = 1)
    }
}
