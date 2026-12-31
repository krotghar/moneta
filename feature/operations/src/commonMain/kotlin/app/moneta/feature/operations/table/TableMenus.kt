package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.feed.FilterChoices
import app.moneta.feature.operations.picker.logic.CategoryTree
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.TableMonths
import app.moneta.feature.operations.table.logic.TableRefs
import app.moneta.feature.operations.table.logic.TableRow
import kotlinx.datetime.YearMonth

/** The menu opened by [TableHost], over the table or its card. */
@Composable
internal fun TableMenus(host: TableHost, content: TableUiState.Content?) {
    if (content != null) BulkDialogs(host, content)
    val menu = host.menu ?: return
    val close = { if (host.menu === menu) host.menu = null }
    if (content == null) return
    // Without its row the menu shows nothing, but would still hold back the keys of the section.
    val gone = when (menu) {
        is TableMenu.PostDate -> content.base.expected.none { it.key == menu.occurrence.key }
        is TableMenu.Row -> content.base.row(menu.key) == null
        is TableMenu.Category -> content.base.row(menu.key) == null
        is TableMenu.Account -> content.base.row(menu.key) == null
        is TableMenu.Tags -> content.base.row(menu.key) == null
        is TableMenu.Bulk -> !host.stillOffers(menu)
    }
    if (gone) {
        LaunchedEffect(menu) { close() }
        return
    }
    // Another menu is another state, even when no frame passes between the two.
    key(menu) { OpenMenu(host, content, menu, close) }
}

@Composable
private fun OpenMenu(host: TableHost, content: TableUiState.Content, menu: TableMenu, close: () -> Unit) {
    when (menu) {
        is TableMenu.Row -> content.base.row(menu.key)?.let { row ->
            MtAnchoredMenu(menu.anchor, rowEntries(host, row, menu), close)
        }
        is TableMenu.Category -> CategoryPicker(host, content.base, menu, close)
        is TableMenu.Account -> content.base.row(menu.key)?.operation?.let { operation ->
            MtAnchoredMenu(menu.anchor, otherAccounts(host, content.base.refs, operation), close, width = 330.dp)
        }
        is TableMenu.Tags -> content.base.row(menu.key)?.operation?.let { operation ->
            val entries = operationTags(host, content.base.refs, operation)
            MtAnchoredMenu(menu.anchor, entries, close, searchHint = "Метка".takeIf { entries.size > FilterChoices.SEARCH_FROM })
        }
        is TableMenu.PostDate -> MtAnchoredMenu(
            menu.anchor,
            listOf(
                MtMenuEntry.Item("Сегодня, ${RuDates.dayMonth(menu.way.today)}", icon = "today") { host.post(menu.occurrence, menu.way.today) },
                MtMenuEntry.Item("По плану, ${RuDates.dayMonth(menu.way.planned)}", icon = "event_repeat") { host.post(menu.occurrence, menu.way.planned) },
            ),
            close,
            width = 260.dp,
        )
        is TableMenu.Bulk -> BulkMenu(host, content, menu, close)
    }
}

private fun rowEntries(host: TableHost, row: TableRow, menu: TableMenu.Row): List<MtMenuEntry> {
    val marked = host.selected()
    if (marked.size >= 2 && marked.any { it.key == row.key }) return markedRowEntries(host, marked, menu.anchor)
    row.occurrence?.let { occurrence ->
        return listOf(
            MtMenuEntry.Item("Провести", icon = "check") { host.post(occurrence, menu.anchor) },
            MtMenuEntry.Item("Пропустить этот раз", icon = "event_busy") { host.skip(occurrence) },
        )
    }
    val id = row.operation?.id ?: return emptyList()
    fun change(text: String, icon: String, field: EditField) =
        MtMenuEntry.Item(text, icon = icon, enabled = host.access(row, field) == EditAccess.Allowed) { host.change(row, field) }
    return listOf(
        MtMenuEntry.Item("Категория…", icon = "category", enabled = host.access(row, EditField.Category) == EditAccess.Allowed) {
            host.openCategory(row, menu.anchor)
        },
        change("Изменить сумму", "payments", EditField.Amount),
        change("Изменить получателя", "storefront", EditField.Payee),
        change("Изменить комментарий", "notes", EditField.Comment),
        MtMenuEntry.Item("Открыть форму", icon = "edit_note") { host.openForm(id) },
        MtMenuEntry.Divider,
        MtMenuEntry.Item("Удалить", icon = "delete", danger = true) { host.delete(id) },
    )
}

/** Live accounts of the same currency: another one would change the amount. */
private fun otherAccounts(host: TableHost, refs: TableRefs, operation: Operation): List<MtMenuEntry> {
    val current = operation.details.primaryAccountId()
    val currency = refs.names.accounts[current]?.currency
    return refs.accounts.filter { it.id == current || (!it.archived && it.currency == currency) }.map { account ->
        MtMenuEntry.Item(account.name, selected = account.id == current) { host.edits.apply(operation.id, FieldEdit.SetAccount(account.id)) }
    }
}

/** A click puts one tag on or takes it off; the others stay. */
private fun operationTags(host: TableHost, refs: TableRefs, operation: Operation): List<MtMenuEntry> {
    val tags = refs.names.tags.values.filter { !it.archived || it.id in operation.tagIds }.sortedBy { it.name.lowercase() }
    if (tags.isEmpty()) return listOf(MtMenuEntry.Header("Меток пока нет: новая добавляется в форме"))
    return tags.map { tag ->
        val on = tag.id in operation.tagIds
        MtMenuEntry.Item(tag.name, icon = if (tag.name == ASSISTANT_TAG) "smart_toy" else "sell", selected = on) {
            host.edits.apply(operation.id, FieldEdit.SetTag(tag.id, !on))
        }
    }
}

internal fun monthEntries(content: TableUiState.Content, onPick: (YearMonth?) -> Unit): List<MtMenuEntry> = buildList {
    val shown = content.filter.month.takeIf { !content.filter.allTime }
    add(MtMenuEntry.Item(ALL_TIME, icon = "all_inclusive", selected = content.filter.allTime) { onPick(null) })
    add(MtMenuEntry.Divider)
    TableMonths.list(content.base.months).forEach { month ->
        val count = content.base.monthCounts[month] ?: 0
        add(MtMenuEntry.Item(monthTitle(month), trailing = operationCount(count), selected = month == shown) { onPick(month) })
    }
}

/** Live accounts and the archived ones that have operations. */
internal fun accountEntries(content: TableUiState.Content, onPick: (AccountId?) -> Unit): List<MtMenuEntry> = buildList {
    val used = content.base.operations.rows.flatMapTo(mutableSetOf()) { it.operation?.details?.accountIds().orEmpty() }
    add(MtMenuEntry.Item("Все счета", selected = content.filter.accountId == null) { onPick(null) })
    add(MtMenuEntry.Divider)
    content.base.refs.accounts.filter { !it.archived || it.id in used }.forEach { account ->
        add(MtMenuEntry.Item(account.name, selected = account.id == content.filter.accountId) { onPick(account.id) })
    }
}

/** A category with subcategories stands for all of them. */
internal fun categoryFilterEntries(
    content: TableUiState.Content,
    colorOf: (CategoryColor) -> Color,
    onPick: (CategoryId?) -> Unit,
): List<MtMenuEntry> = categoryFilterEntries(content.base.refs.categories, content.filter.categoryId, colorOf, onPick)

internal fun categoryFilterEntries(
    categories: List<Category>,
    chosen: CategoryId?,
    colorOf: (CategoryColor) -> Color,
    onPick: (CategoryId?) -> Unit,
): List<MtMenuEntry> = buildList {
    val byId = categories.associateBy { it.id }
    fun item(category: Category, text: String = category.name, group: String = "", alias: String? = null): MtMenuEntry.Item {
        val visual = categoryVisualOf(category, byId)
        return MtMenuEntry.Item(
            text,
            icon = visual.icon,
            keywords = group,
            selected = category.id == chosen,
            avatar = colorOf(visual.color),
            indented = group.isNotEmpty(),
            alias = alias,
        ) { onPick(category.id) }
    }
    add(MtMenuEntry.Item("Все категории", selected = chosen == null) { onPick(null) })
    add(MtMenuEntry.Divider)
    val expenses = setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
    listOf(null to expenses, "Доходы" to setOf(CategoryKind.INCOME)).forEach { (title, kinds) ->
        val nodes = CategoryTree.build(categories, kinds, "")
        if (title != null && nodes.isNotEmpty()) add(MtMenuEntry.Header(title))
        nodes.forEach { node ->
            val name = node.parent.name
            if (node.children.isEmpty()) {
                add(item(node.parent))
            } else {
                add(MtMenuEntry.Header(name, group = true))
                add(item(node.parent, "Вся группа", name, alias = "$name, вся группа"))
                node.children.forEach { add(item(it, group = name)) }
            }
        }
    }
}

internal fun kindEntries(chosen: OperationKind?, onPick: (OperationKind?) -> Unit): List<MtMenuEntry> =
    listOf(MtMenuEntry.Item("Все типы", selected = chosen == null) { onPick(null) }) +
        listOf(OperationKind.EXPENSE, OperationKind.INCOME, OperationKind.TRANSFER, OperationKind.DEBT).map { kind ->
            MtMenuEntry.Item(kindTitle(kind), selected = kind == chosen) { onPick(kind) }
        }

internal fun tagEntries(content: TableUiState.Content, onPick: (TagId?) -> Unit): List<MtMenuEntry> =
    listOf(MtMenuEntry.Item("Все метки", selected = content.filter.tagId == null) { onPick(null) }) +
        content.base.refs.names.tags.values.filter { !it.archived }.sortedBy { it.name.lowercase() }.map { tag ->
            MtMenuEntry.Item(tag.name, icon = "sell", selected = tag.id == content.filter.tagId) { onPick(tag.id) }
        }
