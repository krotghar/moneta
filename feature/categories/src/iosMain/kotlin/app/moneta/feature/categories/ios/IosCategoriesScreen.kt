package app.moneta.feature.categories.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosPageQuestion
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.categories.logic.CategoriesTree
import app.moneta.feature.categories.logic.CategoryGroup
import app.moneta.feature.categories.logic.CategorySegment
import app.moneta.feature.categories.state.CategoriesState
import app.moneta.feature.categories.state.CategoriesViewModel
import app.moneta.feature.categories.state.DirectoryState
import app.moneta.feature.categories.state.DirectoryViewModel
import app.moneta.feature.categories.state.TagEntry
import app.moneta.feature.categories.ui.recurringArchiveWarning
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController

/** What the list of categories asks of the native shell; the ids are UUID strings. */
interface IosCategoriesNavigator {
    fun openCategory(id: String)

    /** The form of a new category, in the group [parentId]. */
    fun addCategory(parentId: String?, income: Boolean)

    /** `null` — a new tag. */
    fun openTag(id: String?)

    fun showMessage(text: String)

    fun ask(question: IosPageQuestion)

    /** «+» adds a tag here, or a category. */
    fun showTags(shown: Boolean)
}

/** «Категории и группы»: expenses, incomes and tags. */
class IosCategoriesScreen(koin: Koin, private val navigator: IosCategoriesNavigator) : IosScreen() {
    private val model: CategoriesViewModel = keep("categories", koin.get { parametersOf(CategorySegment.Expenses) })

    /** Writes with undo, as on a wide window. */
    private val directory: DirectoryViewModel = keep("directory", koin.get())

    init {
        scope.launch { model.messages.collect(navigator::showMessage) }
        scope.launch { directory.messages.collect(navigator::showMessage) }
        scope.launch { model.state.map { it.segment == CategorySegment.Tags }.distinctUntilChanged().collect(navigator::showTags) }
    }

    /** «+» of the strip. */
    fun add() = when (val segment = model.state.value.segment) {
        CategorySegment.Tags -> navigator.openTag(null)
        else -> navigator.addCategory(null, income = segment == CategorySegment.Incomes)
    }

    private val actions = CategoryActions(
        open = { navigator.openCategory(it.text) },
        add = { navigator.addCategory(it.text, income = model.state.value.segment == CategorySegment.Incomes) },
        archive = { category ->
            val rules = directory.state.value.recurringCounts[category.id] ?: 0
            navigator.ask(archiveQuestion(category.name, rules) { directory.archive(category.id) })
        },
        unarchive = directory::unarchive,
        delete = directory::deleteCategory,
        openTag = { navigator.openTag(it.value.toString()) },
        hideTag = directory::setTagHidden,
        deleteTag = directory::deleteTag,
        toggleArchive = model::toggleArchive,
    )

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        val usage by directory.state.collectAsState()
        val items = remember(state, usage) { if (state.isLoading) listOf(CategoryItem.Segments) else categoryItems(state, usage, actions) }
        LinkedList(link, items, menu = { (it as? CategoryItem.Row)?.actions.orEmpty() }) {
            items(items, key = { it.key }, contentType = { it::class }) { item ->
                when (item) {
                    CategoryItem.Segments -> NativeSegments(
                        segments, state.segment.ordinal,
                        {
                            Haptics.selection()
                            model.setSegment(CategorySegment.entries[it])
                        },
                        Modifier.padding(horizontal = IosMetrics.Margin),
                    )
                    is CategoryItem.Title -> GroupTitle(item)
                    is CategoryItem.Gap -> Box(Modifier.height(item.height.dp))
                    is CategoryItem.Row -> Row(item)
                    is CategoryItem.Empty -> EmptyNote(item.symbol, item.title)
                }
            }
        }
    }
}

private val segments = listOf("Расходы", "Доходы", "Метки")

internal val CategoryId.text: String get() = value.toString()

/** [rules] — how many recurring operations of the category go on, [unsaved] — something typed would be lost. */
internal fun archiveQuestion(name: String, rules: Int, unsaved: Boolean = false, run: () -> Unit) = IosPageQuestion(
    "Отправить «$name» в архив? Операции останутся.", "В архив", destructive = true,
    text = listOfNotNull(
        recurringArchiveWarning(rules).takeIf { rules > 0 },
        "Изменения в форме не запишутся.".takeIf { unsaved },
    ).joinToString("\n").ifEmpty { null },
    run = run,
)

internal class CategoryActions(
    val open: (CategoryId) -> Unit,
    val add: (CategoryId) -> Unit,
    val archive: (Category) -> Unit,
    val unarchive: (CategoryId) -> Unit,
    val delete: (CategoryId) -> Unit,
    val openTag: (TagId) -> Unit,
    val hideTag: (TagId, Boolean) -> Unit,
    val deleteTag: (TagId) -> Unit,
    val toggleArchive: () -> Unit,
)

internal sealed interface CategoryItem : LinkedItem {
    data object Segments : CategoryItem {
        override val key = "segments"
        override val height = 36f
    }

    data class Title(override val key: String, val name: String, val actions: List<RowAction>) : CategoryItem {
        override val height = 51f
    }

    data class Gap(override val key: String, override val height: Float) : CategoryItem

    data class Row(
        override val key: String,
        val title: String,
        val place: RowPlace,
        val visual: CategoryVisual?,
        val count: Int?,
        val actions: List<RowAction>,
        val onClick: () -> Unit,
    ) : CategoryItem {
        override val height = 52f
    }

    data class Empty(val symbol: String, val title: String) : CategoryItem {
        override val key = "empty"
        override val height = 380f
    }
}

internal fun categoryItems(state: CategoriesState, usage: DirectoryState, actions: CategoryActions): List<CategoryItem> = buildList {
    add(CategoryItem.Segments)
    if (state.segment == CategorySegment.Tags) addAll(tagItems(state.tags, state.archiveOpen, actions)) else addAll(groupItems(state, usage, actions))
    add(CategoryItem.Gap("end", 24f))
}

private fun tagItems(tags: List<TagEntry>, archiveOpen: Boolean, actions: CategoryActions): List<CategoryItem> {
    fun rows(list: List<TagEntry>) = list.mapIndexed { index, tag ->
        val menu = listOfNotNull(
            RowAction("Изменить", "pencil") { actions.openTag(tag.id) },
            RowAction(if (tag.archived) "Показать" else "Скрыть", if (tag.archived) "eye" else "eye.slash") { actions.hideTag(tag.id, !tag.archived) },
            RowAction("Удалить", "trash", destructive = true) { actions.deleteTag(tag.id) }.takeIf { tag.operationCount == 0 },
        )
        CategoryItem.Row("tag-${tag.id.value}", "#${tag.name}", RowPlace.of(index, list.size), null, tag.operationCount, menu) { actions.openTag(tag.id) }
    }
    val (hidden, shown) = tags.partition { it.archived }
    if (tags.isEmpty()) return listOf(CategoryItem.Empty("number", "Меток пока нет"))
    return buildList {
        add(CategoryItem.Gap("gap-tags", 16f))
        addAll(rows(shown))
        addAll(archive("Скрытые", hidden.size, archiveOpen, actions.toggleArchive) { rows(hidden) })
    }
}

/** A group is a titled card; the categories without a group that follow one another share a card without a title. */
private fun groupItems(state: CategoriesState, usage: DirectoryState, actions: CategoryActions): List<CategoryItem> = buildList {
    val deletable = usage.categories.filter(usage::canDelete).map { it.category.id }.toSet()
    fun menu(category: Category) = listOfNotNull(
        RowAction("Изменить", "pencil") { actions.open(category.id) },
        if (category.archived) {
            RowAction("Вернуть из архива", "arrow.uturn.backward") { actions.unarchive(category.id) }
        } else {
            RowAction("В архив", "archivebox") { actions.archive(category) }
        },
        RowAction("Удалить", "trash", destructive = true) { actions.delete(category.id) }.takeIf { category.id in deletable },
    )
    fun rows(list: List<Pair<Category, CategoryVisual>>) = list.mapIndexed { index, (category, visual) ->
        CategoryItem.Row("cat-${category.id.text}", category.name, RowPlace.of(index, list.size), visual, null, menu(category)) { actions.open(category.id) }
    }
    if (state.groups.isEmpty() && state.archived.isEmpty()) return@buildList Unit.also { add(CategoryItem.Empty("square.grid.2x2.fill", "Категорий пока нет")) }
    val plain = mutableListOf<CategoryGroup>()
    fun flush() {
        if (plain.isEmpty()) return
        add(CategoryItem.Gap("gap-${plain.first().parent.id.text}", if (isEmpty()) 16f else 22f))
        addAll(rows(plain.map { it.parent to it.visual }))
        plain.clear()
    }
    state.groups.forEach { group ->
        if (group.children.isEmpty()) {
            plain += group
        } else {
            flush()
            val add = RowAction("Новая категория", "plus") { actions.add(group.parent.id) }
            add(CategoryItem.Title("group-${group.parent.id.text}", group.parent.name, listOf(add) + menu(group.parent)))
            addAll(rows(group.children.map { it.category to it.visual }))
        }
    }
    flush()
    addAll(archive("Архив", state.archived.size, state.archiveOpen, actions.toggleArchive) { rows(state.archived.map { it.category to it.visual }) })
}

private fun archive(title: String, count: Int, open: Boolean, toggle: () -> Unit, rows: () -> List<CategoryItem>): List<CategoryItem> {
    if (count == 0) return emptyList()
    val row = CategoryItem.Row("archive", if (open) "$title: свернуть" else "$title: $count", RowPlace.Single, null, null, emptyList(), toggle)
    return listOf(CategoryItem.Gap("gap-archive", 22f), row) + if (open) listOf(CategoryItem.Gap("gap-archived", 12f)) + rows() else emptyList()
}

@Composable
private fun Row(item: CategoryItem.Row) {
    val color = item.visual?.let { IosTheme.colors.category(it.color) }
    val count = item.count?.takeIf { it > 0 }
    IosListRow(
        item.place,
        item.title,
        item.onClick,
        amount = count?.toString(),
        amountColor = IosTheme.colors.secondary,
        titleColor = if (item.key == "archive") IosTheme.colors.tint else IosTheme.colors.label,
        spokenAmount = count?.let(::countText),
        actions = item.actions,
        sign = if (item.visual != null && color != null) ({ RowAvatar(sfSymbolOf(item.visual.icon), color) }) else null,
    )
}

/** The name of a group with its menu. */
@Composable
private fun GroupTitle(item: CategoryItem.Title) {
    Row(
        Modifier.fillMaxWidth().padding(start = 32.dp, end = 16.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordsText(
            item.name, IosTheme.type.headline, IosTheme.colors.label,
            Modifier.weight(1f).clearAndSetSemantics {
                heading()
                contentDescription = item.name
            },
        )
        MenuAnchor("Группа ${item.name}", item.actions.map { MenuChoice(it.title, selected = false, symbol = it.symbol, run = it.run) }) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { SfSymbol("ellipsis", 15f, IosTheme.colors.tint, bold = true) }
        }
    }
}

internal fun countText(count: Int): String = CategoriesTree.operationsText(count)
