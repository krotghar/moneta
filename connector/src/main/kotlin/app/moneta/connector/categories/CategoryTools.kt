package app.moneta.connector.categories

import app.moneta.connector.budget.EXACT_NAME
import app.moneta.connector.budget.orFailExact
import app.moneta.connector.operations.RECORD_DELETED_BEFORE
import app.moneta.connector.operations.RECORD_SAVED_BEFORE
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.normalize
import app.moneta.connector.tool.writeTool
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val MAX_NAME = 100

private fun categoryName(text: String): String {
    val name = cleanText(text).trim()
    if (name.isEmpty()) throw ToolError("Имя категории не должно быть пустым")
    if (text.trim().length > MAX_NAME) throw ToolError("Имя категории — не длиннее $MAX_NAME символов")
    return name
}

private fun JsonObjectBuilder.putCategory(category: Category, all: List<Category>) {
    put("id", category.id.value.toString())
    put("name", cleanText(category.name))
    category.parentId?.let { id -> all.firstOrNull { it.id == id } }?.let { put("parent", cleanText(it.name)) }
    put("kind", category.kind.name.lowercase())
    if (category.archived) put("archived", true)
}

private fun JsonObjectBuilder.putNotes(vararg texts: String) = putJsonArray("notes") { texts.forEach { add(it) } }

/** Родитель новой подкатегории: те же правила, что у формы категории в приложении. */
private suspend fun ToolContext.parentCategory(text: String, kind: CategoryKind?): Category {
    val parent = lookup.category(text).orFailExact({ it.id.value.toString() }, { it.name })
    val name = cleanText(parent.name)
    if (parent.archived) throw ToolError("Категория «$name» в архиве")
    if (parent.parentId != null) throw ToolError("«$name» — уже подкатегория: уровней только два")
    if (kind != null && parent.kind != kind && parent.kind != CategoryKind.BOTH) {
        throw ToolError("Вид подкатегории должен совпадать с видом «$name» (${parent.kind.name.lowercase()})")
    }
    return parent
}

private val createCategory = writeTool(
    name = "create_category",
    title = "Новая категория",
    description = "Создаёт категорию или подкатегорию; у категории расходов сразу появляется конверт. Удалить или " +
        "архивировать категорию отсюда нельзя. Если такая или похожая уже есть, новая не создаётся (created=false): " +
        "предложи пользователю существующую из ответа. Только если нужна именно новая — повтори с allow_similar=true и " +
        "новым request_id. Родитель: $EXACT_NAME",
    destructive = false,
    input = {
        text("name", "Имя, до $MAX_NAME символов", required = true)
        text("parent", "Родитель (имя или id), если нужна подкатегория")
        choice("kind", listOf("expense", "income", "both"), "Расходы, доходы или оба; по умолчанию как у родителя, иначе expense")
        flag("allow_similar", "true — создать, несмотря на похожие имена")
    },
) { args ->
    val name = categoryName(args.requireText("name"))
    val kind = args.choice("kind")?.let { CategoryKind.valueOf(it.uppercase()) }
    var existing: Category? = null
    var similar = emptyList<Category>()
    // Все проверки внутри create: повтор после перезапуска нашёл бы собственную запись как похожую.
    val created = createOnce(exists = { categoryRecord(it) != null }) {
        val parent = args.text("parent")?.let { parentCategory(it, kind) }
        val newKind = kind ?: parent?.kind?.takeIf { it != CategoryKind.BOTH } ?: CategoryKind.EXPENSE
        val others = categories.observeCategories().first().filter { !it.isSystem && it.id != parent?.id }
        existing = others.firstOrNull {
            !it.archived && it.parentId == parent?.id && normalize(it.name) == normalize(name) &&
                (it.kind == newKind || it.kind == CategoryKind.BOTH || newKind == CategoryKind.BOTH)
        }
        if (existing != null) return@createOnce null
        similar = others.filter { similarNames(it.name, name) }
        if (similar.isNotEmpty() && !args.flag("allow_similar")) return@createOnce null
        categories.create(CategoryInput(parent?.id, name, newKind, archived = false, color = null, icon = null))
    }
    val all = categories.observeCategories().first()
    val found = existing
    when {
        found != null -> buildJsonObject {
            put("created", false)
            putCategory(found, all)
            putNotes("Такая категория уже есть")
        }
        created.value == null && !created.repeated -> buildJsonObject {
            put("created", false)
            putNotes("Есть похожие категории. Если нужна именно новая — allow_similar: true и новый request_id")
            boundedList("similar", similar.map { category -> buildJsonObject { putCategory(category, all) } })
        }
        categoryRecord(created.id)?.deleted == true -> buildJsonObject {
            put("id", created.id.toString())
            put("deleted", true)
            putNotes(RECORD_DELETED_BEFORE)
        }
        else -> buildJsonObject {
            put("created", true)
            putCategory(all.first { it.id == CategoryId(created.id) }, all)
            if (created.repeated) putNotes(RECORD_SAVED_BEFORE)
        }
    }
}

private val renameCategory = writeTool(
    name = "rename_category",
    title = "Переименовать категорию",
    description = "Меняет имя категории; вид, родитель и суммы конверта не меняются. Категория: $EXACT_NAME " +
        "Покажи «было → стало».",
    destructive = true,
    input = {
        text("category", "Категория: имя, «Родитель / Имя» или id", required = true)
        text("name", "Новое имя, до $MAX_NAME символов", required = true)
    },
) { args ->
    val name = categoryName(args.requireText("name"))
    val category = lookup.category(args.requireText("category")).orFailExact({ it.id.value.toString() }, { it.name })
    val all = categories.observeCategories().first()
    if (category.name != name) {
        val taken = all.any {
            !it.isSystem && it.id != category.id && it.parentId == category.parentId && normalize(it.name) == normalize(name)
        }
        if (taken) throw ToolError("Категория «$name» уже есть на этом уровне")
        categories.update(
            category.id,
            CategoryInput(category.parentId, name, category.kind, category.archived, category.color, category.icon),
        )
    }
    buildJsonObject {
        put("id", category.id.value.toString())
        putJsonObject("name") {
            put("before", cleanText(category.name))
            put("after", name)
        }
        category.parentId?.let { id -> all.firstOrNull { it.id == id } }?.let { put("parent", cleanText(it.name)) }
    }
}

/** Создание и переименование категорий (A4). */
internal val categoryTools: List<ConnectorTool> = listOf(createCategory, renameCategory)
