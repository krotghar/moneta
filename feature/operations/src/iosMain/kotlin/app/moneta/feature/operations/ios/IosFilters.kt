package app.moneta.feature.operations.ios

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
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.feed.FilterItem
import kotlinx.datetime.YearMonth

internal class FilterActions(
    val month: (YearMonth?) -> Unit,
    val account: (AccountId?) -> Unit,
    val category: (CategoryId?) -> Unit,
    val tag: (TagId?) -> Unit,
    val reset: () -> Unit,
)

/** The filters over the feed, in a row that scrolls sideways; the cross stands still before them while any is on. */
@Composable
internal fun FilterRow(item: IosFeedItem.Filters, actions: FilterActions) {
    val chosen = item.chosen
    Row(Modifier.fillMaxWidth().padding(bottom = 7.dp)) {
        if (chosen.hasChips) ResetFilters(actions.reset, Modifier.padding(start = 11.dp))
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = if (chosen.hasChips) 3.dp else IosMetrics.Margin, end = IosMetrics.Margin),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { FilterChips(item, actions) }
    }
}

@Composable
private fun FilterChips(item: IosFeedItem.Filters, actions: FilterActions) {
    val chosen = item.chosen
    val menus = item.menus
    FilterChip("Время", item.chips.month, chosen.month != null, monthChoices(menus.months, chosen.month, actions.month))
    FilterChip(
        "Счёт",
        item.chips.account,
        chosen.accountId != null,
        listOf(MenuChoice("Все счета", chosen.accountId == null) { actions.account(null) }) + menus.accounts.map { it.choice(chosen.accountId, actions.account) },
    )
    if (menus.categories.isNotEmpty()) {
        FilterChip("Категория", item.chips.category, chosen.categoryId != null, categoryChoices(menus.categories, chosen.categoryId, actions.category))
    }
    if (menus.tags.isNotEmpty()) {
        FilterChip(
            "Метка",
            if (chosen.tagId != null) "#${item.chips.tag}" else item.chips.tag,
            chosen.tagId != null,
            listOf(MenuChoice("Все метки", chosen.tagId == null) { actions.tag(null) }) + menus.tags.map { it.choice(chosen.tagId, actions.tag) },
        )
    }
}

private fun <T : Any> FilterItem<T>.choice(chosen: T?, onChoose: (T?) -> Unit) = MenuChoice(label, value == chosen) { onChoose(value) }

/** The months of the last year at once, an older year in a submenu of its own. */
internal fun monthChoices(months: List<FilterItem<YearMonth>>, chosen: YearMonth?, onChoose: (YearMonth?) -> Unit): List<MenuChoice> {
    val years = months.groupBy { it.section }.values.toList()
    return buildList {
        add(MenuChoice("Всё время", chosen == null) { onChoose(null) })
        years.firstOrNull()?.forEach { add(it.choice(chosen, onChoose)) }
        years.drop(1).forEach { year ->
            add(MenuChoice(year.first().section.orEmpty(), selected = false, children = year.map { it.choice(chosen, onChoose) }))
        }
    }
}

/** A group opens its envelopes; the group as a whole is the first of them. */
internal fun categoryChoices(categories: List<FilterItem<CategoryId>>, chosen: CategoryId?, onChoose: (CategoryId?) -> Unit): List<MenuChoice> {
    val groups = mutableListOf<MutableList<FilterItem<CategoryId>>>()
    categories.forEach { if (it.indented && groups.isNotEmpty()) groups.last() += it else groups += mutableListOf(it) }
    return listOf(MenuChoice("Все категории", chosen == null) { onChoose(null) }) + groups.map { group ->
        val root = group.first()
        if (group.size == 1) {
            root.choice(chosen, onChoose)
        } else {
            val whole = MenuChoice("Вся группа", root.value == chosen) { onChoose(root.value) }
            MenuChoice(root.label, selected = false, children = listOf(whole) + group.drop(1).map { it.choice(chosen, onChoose) })
        }
    }
}

@Composable
private fun FilterChip(name: String, value: String, on: Boolean, choices: List<MenuChoice>) {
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

@Composable
private fun ResetFilters(onReset: () -> Unit, modifier: Modifier) {
    val colors = IosTheme.colors
    Box(
        modifier.defaultMinSize(44.dp, 44.dp)
            .clickable(interactionSource = null, indication = null, onClick = onReset)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = "Сбросить фильтры"
                onClick { onReset(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clip(CircleShape).background(colors.fill).size(chipHeight()), contentAlignment = Alignment.Center) { SfSymbol("xmark", 12f, colors.label) }
    }
}

private val ChipWidth = 230.dp
private val LargeChipWidth = 320.dp

@Composable
private fun chipHeight() = if (IosTheme.type.large) 44.dp else 34.dp
