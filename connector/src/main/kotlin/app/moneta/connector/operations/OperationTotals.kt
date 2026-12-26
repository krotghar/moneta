package app.moneta.connector.operations

import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.money
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.FlowType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.uuid.Uuid

internal fun JsonObjectBuilder.putMissingRates(missing: Map<CurrencyCode, Int>) {
    if (missing.isEmpty()) return
    putJsonArray("missing_rates") {
        missing.forEach { (currency, count) ->
            addJsonObject {
                put("currency", currency.value)
                put("operations", count)
            }
        }
    }
}

internal fun incompleteNote(missing: Map<CurrencyCode, Int>): String =
    "Итог неполный: " + missing.entries.joinToString { (currency, count) -> "нет курса ${currency.value} для операций: $count" }

/** Строка «Найдено» ленты: потрачено и получено по всем найденным, переводы не входят. `null` сумма — ни у одной операции нет курса. */
internal class FeedTotals(
    val spent: Money?,
    val received: Money?,
    val approximate: Boolean,
    val missing: Map<CurrencyCode, Int>,
)

private class FeedFlow(val money: Money, val date: LocalDate, val income: Boolean)

private fun Directory.feedFlow(operation: Operation): FeedFlow? = when (val details = operation.details) {
    is OperationDetails.Expense -> FeedFlow(money(details.accountId, details.amountMinor), operation.date, income = false)
    is OperationDetails.Income -> FeedFlow(money(details.accountId, details.amountMinor), operation.date, income = true)
    is OperationDetails.Debt ->
        FeedFlow(money(details.accountId, details.amountMinor), operation.date, details.direction == DebtDirection.RECEIVED)
    is OperationDetails.Transfer -> null
}

/** `null` — не в чем считать: основной валюты нет, а валюты разные. */
internal suspend fun ToolContext.feedTotals(found: List<Found>, directory: Directory): FeedTotals? {
    val flows = found.mapNotNull { directory.feedFlow(it.operation) }
    val currencies = flows.mapTo(mutableSetOf()) { it.money.currency }
    val target = settings.observeBudgetSettings().first().mainCurrency ?: currencies.singleOrNull() ?: return null
    val table = get<RateConverter>().table(currencies + target, today())
    val missing = linkedMapOf<CurrencyCode, Int>()
    fun total(income: Boolean): Money? {
        val own = flows.filter { it.income == income }
        val converted = own.mapNotNull { flow ->
            when (val result = table.convert(flow.money, target, flow.date)) {
                is Conversion.Converted -> result.result
                is Conversion.MissingRate -> {
                    missing[result.currency] = (missing[result.currency] ?: 0) + 1
                    null
                }
            }
        }
        // Ноль сказал бы, что трат не было.
        return if (own.isNotEmpty() && converted.isEmpty()) null else converted.sum(target)
    }
    return FeedTotals(total(income = false), total(income = true), currencies.any { it != target }, missing)
}

/** «1 операция не вошла», «2 операции не вошли», «5 операций не вошли». */
internal fun leftOut(count: Int): String = when {
    count % 100 in 11..14 -> "$count операций не вошли"
    count % 10 == 1 -> "$count операция не вошла"
    count % 10 in 2..4 -> "$count операции не вошли"
    else -> "$count операций не вошли"
}

internal enum class Flow { EXPENSE, INCOME }

internal val GROUPINGS = listOf("category", "payee", "account", "month", "tag")

/** Потоки «Аналитики» по отобранным операциям: свои расчёты здесь не ведутся. */
internal class Summary(private val book: AnalyticsBook, private val ids: Set<Uuid>, private val directory: Directory) {
    private val flows = book.flows.filter { it.operationId.value in ids }
    private val warnings = book.warnings.filterIsInstance<AnalyticsWarning.MissingRate>().filter { it.operationId.value in ids }

    val missing: Map<CurrencyCode, Int> = warnings.groupingBy { it.currency }.eachCount()

    /** Переводы между счетами бюджета и всё, что прошло мимо счетов бюджета. */
    val notCounted: Int = (ids - flows.mapTo(mutableSetOf()) { it.operationId.value } - warnings.map { it.operationId.value }.toSet()).size

    /** Операции другого направления: в итог [flow] они не входят, их покажет вызов с другим `flow`. */
    fun ofOtherFlow(flow: Flow): Int = selected(if (flow == Flow.EXPENSE) Flow.INCOME else Flow.EXPENSE).size

    /** Возвращённое из накоплений — ни расход, ни доход. */
    val savingsBack: Int = flows.count { it.type == FlowType.INCOME && it.isSavingsTransfer }

    /** Переведённое в накопления из «Свободно»: ни расход конверта, ни доход. */
    val setAside: Int = flows.count { it.type == FlowType.SET_ASIDE }

    private fun json(minor: Long) = money(Money(minor, book.mainCurrency))

    /** Возврат уменьшает сумму расхода, но не число операций. Деньги, взятые из накоплений, — не доход. */
    private fun selected(flow: Flow): List<AnalyticsFlow> = when (flow) {
        Flow.EXPENSE -> flows.filter { it.type == FlowType.EXPENSE || it.type == FlowType.REFUND }
        Flow.INCOME -> flows.filter { it.type == FlowType.INCOME && !it.isSavingsTransfer }
    }

    private fun signed(flow: AnalyticsFlow): Long = if (flow.type == FlowType.REFUND) -flow.amount.amountMinor else flow.amount.amountMinor

    fun total(flow: Flow): String = json(selected(flow).sumOf(::signed))

    private inner class Row(val id: Uuid?, val name: String, flows: List<AnalyticsFlow>) {
        val amount = flows.sumOf(::signed)
        val count = flows.count { it.type != FlowType.REFUND }

        fun json(): JsonObject = buildJsonObject {
            if (id != null) put("id", id.toString())
            put("name", name)
            put("amount", json(amount))
            put("operations", count)
        }
    }

    /** [nested] — выбрана категория: строки по её подкатегориям, иначе по верхним категориям. */
    fun rows(groupBy: String, flow: Flow, nested: Boolean): List<JsonObject> {
        val flows = selected(flow)
        val rows = when (groupBy) {
            "category" -> flows.groupBy { if (nested) it.categoryId else it.topCategoryId }.map { (id, list) ->
                Row(id.value.takeIf { id != CategoryId.UNCATEGORIZED }, directory.categoryName(id), list)
            }.filter { it.amount != 0L }
            "payee" -> flows.groupBy { it.payeeId }.map { (id, list) ->
                Row(id?.value, id?.let(directory::payeeName) ?: "Без получателя", list)
            }.filter { it.amount != 0L || it.count > 0 }
            "account" -> flows.groupBy { it.accountId }.map { (id, list) -> Row(id.value, directory.accountName(id), list) }
            "tag" -> flows.flatMap { item -> item.tagIds.ifEmpty { setOf(null) }.map { it to item } }
                .groupBy({ it.first }, { it.second })
                .map { (id, list) -> Row(id?.value, id?.let { tag -> directory.tagName(tag) } ?: "Без меток", list) }
            else -> error("Unknown grouping")
        }
        val withoutLast = groupBy == "payee" || groupBy == "tag"
        return rows.sortedWith(
            compareBy<Row> { withoutLast && it.id == null }.thenByDescending { it.amount }.thenByDescending { it.count }.thenBy { it.name },
        ).map { it.json() }
    }

    private fun JsonObjectBuilder.putMonth(flows: List<AnalyticsFlow>) {
        val (savings, own) = flows.partition { it.isSavingsTransfer }
        put("expense", json(own.filter { it.type != FlowType.INCOME }.sumOf(::signed)))
        put("income", json(own.filter { it.type == FlowType.INCOME }.sumOf(::signed)))
        put("savings_transfers", json(savings.sumOf { if (it.type == FlowType.INCOME) -signed(it) else signed(it) }))
    }

    fun months(): List<JsonObject> = flows.groupBy { it.date.yearMonth }.toSortedMap().map { (month, list) ->
        buildJsonObject {
            put("month", month.toString())
            putMonth(list)
        }
    }

    fun JsonObjectBuilder.putMonthsTotal() = putJsonObject("total_amount") { putMonth(flows) }
}

internal suspend fun ToolContext.summary(ids: Set<Uuid>, directory: Directory): Summary =
    when (val state = analytics.observeBook().first()) {
        AnalyticsState.NotConfigured -> throw ToolError("В приложении не выбрана основная валюта: итоги посчитать нельзя")
        is AnalyticsState.Ready -> Summary(state.book, ids, directory)
    }
