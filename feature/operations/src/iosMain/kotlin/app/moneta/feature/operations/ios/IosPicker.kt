package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.FittedText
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
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.feature.operations.picker.PayeePick
import app.moneta.feature.operations.picker.PayeePickerState
import app.moneta.feature.operations.picker.PayeePickerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What a category is in its card. */
internal enum class PickLevel { Plain, Group, Child }

/** A line of the lists the entry opens: categories, payees, tags. */
internal sealed interface PickItem : LinkedItem {
    data class Header(override val key: String, val title: String) : PickItem {
        override val height = 51f
    }

    data class Gap(override val key: String, override val height: Float = 16f) : PickItem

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
        val level: PickLevel = PickLevel.Plain,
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
                is PickItem.Gap -> Spacer(Modifier.height(item.height.dp))
                is PickItem.Row -> PickRow(item)
            }
        }
        if (items.isEmpty()) item(key = "empty") { EmptyNote("search_off", emptyTitle) }
    }
}

private val ChildIndent = 16.dp

/** Between the parts of `PressableRow`. */
private val RowSpacing = 12.dp

@Composable
private fun PickRow(item: PickItem.Row) {
    val colors = IosTheme.colors
    val large = IosTheme.type.large
    val separator = when {
        item.symbol == null || IosTheme.type.huge -> IosMetrics.Margin
        item.level == PickLevel.Plain -> IosMetrics.TextInset
        else -> IosMetrics.TextInset + ChildIndent
    }
    GroupCell(item.place, separatorInset = separator) {
        val spoken = listOf(item.title, item.subtitle, spokenAmount(item.value), if (item.checked) "выбрано" else "").filter { it.isNotEmpty() }.joinToString(", ")
        PressableRow(item.onPick, Modifier.spokenRow(spoken, item.menu, onClick = item.onPick)) {
            if (item.level == PickLevel.Child) Spacer(Modifier.width(ChildIndent - RowSpacing))
            item.symbol?.let { RowAvatar(it, colors.category(item.color)) }
            Column(Modifier.weight(1f)) {
                IosText(item.title, if (item.level == PickLevel.Group) IosTheme.type.headline else IosTheme.type.body, if (item.accent) colors.tint else colors.label)
                if (item.subtitle.isNotEmpty()) IosText(item.subtitle, IosTheme.type.subheadline, colors.secondary)
                if (large) PickValue(item)
            }
            if (!large) PickValue(item)
            if (item.checkable) MtIcon("check", size = 20.dp, tint = if (item.checked) colors.tint else Color.Transparent)
        }
    }
}

@Composable
private fun PickValue(item: PickItem.Row) {
    if (item.value.isEmpty()) return
    val color = if (item.negative) IosTheme.colors.red else IosTheme.colors.secondary
    val style = IosTheme.type.body.tabular()
    if (IosTheme.type.large) FittedText(item.value, style, color) else IosText(item.value, style, color, maxLines = 1)
}

/** «Nothing» as the first choice of a list. */
internal fun noneRow(title: String, checked: Boolean, onPick: () -> Unit): List<PickItem> =
    listOf(PickItem.Row("none", title, RowPlace.Single, symbol = "block", checked = checked, onPick = onPick), PickItem.Gap("gap-none"))

/** The payees by the search: a new name first, then the known ones. */
internal fun payeeItems(
    payees: PayeePickerViewModel,
    list: PayeePickerState,
    hasPayee: Boolean,
    scope: CoroutineScope,
    onPick: (PayeePick?) -> Unit,
): List<PickItem> {
    val none = if (hasPayee && list.query.isBlank()) noneRow("Без получателя", checked = false) { onPick(null) } else emptyList()
    val create = list.createName?.let { name ->
        listOf(
            PickItem.Row("create", "Добавить «$name»", RowPlace.Single, accent = true) { scope.launch { payees.create(name)?.let(onPick) } },
            PickItem.Gap("gap"),
        )
    }.orEmpty()
    return none + create + list.items.mapIndexed { index, item ->
        val visual = item.categoryVisual
        PickItem.Row(
            key = item.id.value.toString(),
            title = item.name,
            place = RowPlace.of(index, list.items.size),
            symbol = visual?.icon ?: "storefront",
            color = visual?.color ?: CategoryColor.Graphite,
        ) { onPick(payees.pickOf(item)) }
    }
}
