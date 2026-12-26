package app.moneta.connector.operations

import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.connector.tool.readTool
import app.moneta.core.model.operation.OperationKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val DEFAULT_LIMIT = 20
private const val MAX_LIMIT = 100

private const val SEARCH_DESCRIPTION =
    "Найти операции семьи по тексту, получателю, счёту, категории, метке, виду, сумме и датам. Зови, чтобы ответить на вопрос об " +
        "истории, найти id для правки или удаления, проверить, записана ли операция. Все условия действуют вместе; начинай с " +
        "одного-двух, не нашлось — ослабь. found — сколько найдено всего, в operations — страница; следующая — с offset = " +
        "next_offset. total_amount — потрачено и получено по всем найденным, как в ленте приложения, без переводов. Для разбивки по " +
        "категориям или месяцам зови summarize_operations, сам страницы не складывай. Если есть missing_rates, скажи " +
        "пользователю, что итог неполный. status=deleted — удалённые (для restore_operation), status=planned — запланированные."

private const val SUMMARY_DESCRIPTION =
    "Итоги по операциям семьи: сколько потрачено или получено по категориям, получателям, месяцам, счетам или меткам, в основной " +
        "валюте. Зови на вопросы «сколько ушло на…», «на что тратим», «сравни месяцы»; сам операции не складывай. Считает как " +
        "«Аналитика» приложения: только счета в бюджете, возвраты уменьшают расход, переводы между счетами бюджета не входят. " +
        "Перевод из бюджета в накопления из конверта — расход, а с group_by=month он не расход, а отдельно, в " +
        "savings_transfers. Такой перевод без категории взят из «Свободно»: не расход, он только в savings_transfers. " +
        "total_amount — общий итог. complete=false значит, что для части операций нет курса: назови сумму неполной и скажи, " +
        "каких валют не хватает. Для расходов за период передай from и to; без них — вся история."

internal val searchOperations: ConnectorTool = readTool(
    name = "search_operations",
    title = "Найти операции",
    description = SEARCH_DESCRIPTION,
    input = {
        operationFilters()
        choice("status", listOf(DONE, PLANNED, DELETED), "done — проведённые, по умолчанию; planned — запланированные; deleted — удалённые")
        integer("limit", "Сколько показать, 1–$MAX_LIMIT; по умолчанию $DEFAULT_LIMIT")
        integer("offset", "Сколько пропустить; по умолчанию 0")
    },
) { args ->
    val status = args.choice("status")
    val limit = args.integer("limit") ?: DEFAULT_LIMIT
    if (limit !in 1..MAX_LIMIT) throw ToolError("Параметр «limit» — от 1 до $MAX_LIMIT")
    val offset = args.integer("offset") ?: 0
    if (offset < 0) throw ToolError("Параметр «offset» не может быть меньше нуля")
    val directory = directory()
    val query = operationQuery(args, directory)
    val found = when (status) {
        PLANNED -> plannedOperations(query)
        DELETED -> deletedOperations(query)
        else -> doneOperations(query)
    }
    val items = found.drop(offset).take(limit).map { item ->
        buildJsonObject {
            put("id", item.operation.id.value.toString())
            directory.fieldsOf(Shown(item.operation, item.status), fullComment = false).forEach { (name, field) -> put(name, field.json) }
            item.deletedAt?.let { put("deleted_at", it.toString()) }
        }
    }
    val page = buildJsonObject { boundedList("operations", items, total = found.size) }
    // Не limit: длинные операции могли не влезть в ответ, и следующая страница начинается с них.
    val next = offset + (page.getValue("operations") as JsonArray).size
    val plannedFound = if (status == null) plannedOperations(query).size else 0
    val isDone = status == null || status == DONE
    val totals = if (isDone) feedTotals(found, directory) else null
    val noCurrency = isDone && totals == null && found.any { it.operation.details.kind != OperationKind.TRANSFER }
    val notes = listOfNotNull(
        totals?.missing?.takeIf { it.isNotEmpty() }?.let(::incompleteNote),
        "Итога нет: в приложении не выбрана основная валюта, а валюты разные".takeIf { noCurrency },
    )
    buildJsonObject {
        put("found", found.size)
        page.forEach { (name, value) -> put(name, value) }
        if (next < found.size) put("next_offset", next)
        if (plannedFound > 0) put("planned_found", plannedFound)
        if (totals != null) {
            putJsonObject("total_amount") {
                totals.spent?.let { put("spent", money(it)) }
                totals.received?.let { put("received", money(it)) }
                if (totals.approximate) put("approximate", true)
            }
            putMissingRates(totals.missing)
        }
        if (notes.isNotEmpty()) putJsonArray("notes") { notes.forEach { add(it) } }
    }
}

internal val summarizeOperations: ConnectorTool = readTool(
    name = "summarize_operations",
    title = "Итоги по операциям",
    description = SUMMARY_DESCRIPTION,
    input = {
        choice("group_by", GROUPINGS, "По чему сгруппировать", required = true)
        choice(
            "flow", listOf("expense", "income"),
            "expense — расходы, по умолчанию: возвраты покупок их уменьшают, выданный долг входит; income — доходы, полученный " +
                "долг входит. С group_by=month не нужен: там есть и то и другое",
        )
        operationFilters()
    },
) { args ->
    val groupBy = args.requireChoice("group_by")
    val byMonth = groupBy == "month"
    if (byMonth && args.text("flow") != null) throw ToolError("С group_by=month параметр «flow» не нужен: в строках и расходы, и доходы")
    val directory = directory()
    val query = operationQuery(args, directory)
    query.account?.takeIf { !it.inBudget }?.let {
        throw ToolError("Счёт «${cleanText(it.name)}» вне бюджета, в аналитику он не входит. Итог даст search_operations (total_amount)")
    }
    val flow = when (args.choice("flow")) {
        "income" -> Flow.INCOME
        "expense" -> Flow.EXPENSE
        else -> if (query.kind == OperationKind.INCOME) Flow.INCOME else Flow.EXPENSE
    }
    val summary = summary(doneOperations(query).ids(), directory)
    // Отобранное, но не посчитанное называется: иначе итог выглядел бы полным.
    val otherFlow = if (byMonth) 0 else summary.ofOtherFlow(flow)
    val rows: List<JsonObject> = if (byMonth) summary.months() else summary.rows(groupBy, flow, nested = query.category != null)
    val notes = listOfNotNull(
        summary.missing.takeIf { it.isNotEmpty() }?.let(::incompleteNote),
        summary.notCounted.takeIf { it > 0 }?.let { "${leftOut(it)}: переводы между счетами бюджета или счета вне бюджета" },
        otherFlow.takeIf { it > 0 }?.let { count ->
            if (flow == Flow.EXPENSE) {
                "${leftOut(count)}: это доходы, их итог — с flow=income"
            } else {
                "${leftOut(count)}: это расходы и возвраты покупок, их итог — с flow=expense"
            }
        },
        summary.setAside.takeIf { it > 0 && !byMonth && flow == Flow.EXPENSE }
            ?.let { "${leftOut(it)}: перевод в накопления из «Свободно» — не расход, он виден с group_by=month" },
        summary.savingsBack.takeIf { it > 0 && !byMonth }
            ?.let { "${leftOut(it)}: возврат из накоплений — не доход и не расход, он виден с group_by=month" },
    )
    buildJsonObject {
        put("group_by", groupBy)
        if (!byMonth) put("flow", flow.name.lowercase())
        query.from?.let { put("from", it.toString()) }
        query.to?.let { put("to", it.toString()) }
        if (byMonth) with(summary) { putMonthsTotal() } else put("total_amount", summary.total(flow))
        put("complete", summary.missing.isEmpty())
        putMissingRates(summary.missing)
        if (groupBy == "tag") put("rows_overlap", true)
        boundedList("rows", rows)
        if (summary.notCounted > 0) put("not_counted", summary.notCounted)
        if (notes.isNotEmpty()) putJsonArray("notes") { notes.forEach { add(it) } }
    }
}
