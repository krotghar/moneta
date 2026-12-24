package app.moneta.connector.categories

import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.readTool
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val listCategories = readTool(
    name = "list_categories",
    title = "Категории",
    description = "Категории расходов и доходов семьи; у подкатегории указано имя родителя.",
    input = { flag("include_archived", "Показать и архивные категории") },
) { args ->
    val all = categories.observeCategories().first()
    val names = all.associate { it.id to it.name }
    val includeArchived = args.flag("include_archived")
    val items = all.filter { !it.isSystem && (includeArchived || !it.archived) }.map { category ->
        buildJsonObject {
            put("id", category.id.value.toString())
            put("name", cleanText(category.name))
            put("parent", category.parentId?.let(names::get)?.let(::cleanText))
            put("kind", category.kind.name.lowercase())
            put("archived", category.archived)
        }
    }
    buildJsonObject { boundedList("categories", items) }
}

internal val categoryListTools = listOf(listCategories)
