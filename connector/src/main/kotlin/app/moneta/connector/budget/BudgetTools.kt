package app.moneta.connector.budget

import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.money
import app.moneta.connector.tool.normalize
import app.moneta.connector.tool.parseAmount
import app.moneta.connector.tool.readTool
import app.moneta.connector.tool.writeTool
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.overspent
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val MAX_ENVELOPES = 50
private const val SET = "set"
private const val ADD = "add"
private const val FREE = "free"
private val FREE_NAMES = setOf(FREE, "свободно", "свободные")

private const val CHOOSING =
    "Конверт — имя категории, «Родитель / Имя» или id; свои деньги родительской категории — отдельный конверт с её именем. " +
        "$EXACT_NAME Покажи пользователю «было → стало», в том числе конверты с indirect: их деньги изменились без прямой " +
        "правки, — и заметки notes."

/** Строка списка `get_budget`; у месяца до начала бюджета [available] неизвестно. */
private class Row(
    val id: CategoryId,
    val allocated: Money,
    val activity: Money,
    val available: Money?,
    val carryover: Money? = null,
    val covered: Money? = null,
    val expected: Money? = null,
)

private val getBudget = readTool(
    name = "get_budget",
    title = "Бюджет месяца",
    description = "Бюджет месяца по конвертам, как на экране приложения: «Свободно», распределено, потрачено, доступно, " +
        "перерасходы, расход без категории, ожидаемые доходы и расходы до конца месяца. Поле incomplete — цифры неполные, " +
        "скажи об этом пользователю.",
    input = { month("month", "Месяц; по умолчанию текущий") },
) { args ->
    val month = args.month("month") ?: currentMonth()
    guardAmounts { budgetResponse(month) }
}

private suspend fun ToolContext.budgetResponse(month: YearMonth): JsonObject {
    val snapshot = readyMonth(month)
    val view = snapshot.month
    val main = view.mainCurrency
    val active = view as? BudgetMonth.Active
    val refs = envelopeRefs()
    val archived = categories.observeCategories().first().filter { it.archived }.map { it.id }.toSet()
    val rows = when (view) {
        is BudgetMonth.Active -> view.envelopes.map {
            Row(
                it.categoryId, it.allocated.total, it.activity.total, it.available.total,
                it.carryover.total, it.covered.total, it.expected.total,
            )
        }
        is BudgetMonth.BeforeStart -> view.envelopes.map { Row(it.categoryId, it.allocated.total, it.activity.total, null) }
    }
    val spending = when (view) {
        is BudgetMonth.Active -> view.envelopes.flatMap { it.activity.lines }
        is BudgetMonth.BeforeStart -> view.envelopes.flatMap { it.activity.lines }
    }.map { it.amount }
    val refunds = spending.filter { it.amountMinor > 0 }.sum(main)
    // «Без категории» без своих денег в списке не показывается, как на экране.
    val listed = rows.filter {
        it.id != CategoryId.UNCATEGORIZED || !it.allocated.isZero || (it.available?.amountMinor ?: 0L) > 0L
    }
    val uncategorizedWarnings = if (month < currentMonth()) readyMonth(currentMonth()).month.warnings else emptyList()
    val unrated = currenciesWithoutRate(month, main)

    return buildJsonObject {
        put("month", month.toString())
        put("main_currency", main.value)
        put("start_month", view.startMonth.toString())
        if (active != null) put("free", money(active.free.total)) else put("note", "Месяц до начала бюджета: справочно")
        putJsonObject("totals") {
            put("allocated", money(rows.map { it.allocated }.sum(main)))
            put("spent", money(-spending.filter { it.amountMinor < 0 }.sum(main)))
            if (!refunds.isZero) put("refunds", money(refunds))
            if (active != null) put("available", money(rows.mapNotNull { it.available }.sum(main)))
        }
        if (active != null) {
            val overspent = active.overspent()
            putJsonObject("overspent") {
                put("count", overspent.size)
                put("total", money(-overspent.map { it.available.total }.sum(main)))
            }
        }
        putJsonObject("uncategorized") {
            put("count", snapshot.uncategorized.size)
            put("amount", money(-snapshot.uncategorized.map { it.amount }.sum(main)))
            incomplete(uncategorizedWarnings, main)?.let { put("incomplete", it) }
        }
        putJsonObject("expected_income") {
            put("count", snapshot.expectedIncome.items.size)
            put("total", money(snapshot.expectedIncome.total ?: Money.zero(main)))
            if (unrated.isNotEmpty()) {
                val list = unrated.joinToString { it.value }
                put("incomplete", "Ожидаемые доходы могут быть неполными: нет курса $list к основной валюте ${main.value}.")
            }
        }
        if (active != null) put("expected_expenses", money(rows.mapNotNull { it.expected }.sum(main)))
        incomplete(view.warnings, main)?.let { put("incomplete", it) }
        boundedList("envelopes", listed.map { row -> envelopeRow(row, refs[row.id] ?: EnvelopeRef(row.id, "", null), row.id in archived) })
    }
}

private fun envelopeRow(row: Row, ref: EnvelopeRef, archived: Boolean) = buildJsonObject {
    putRef(ref)
    put("allocated", money(row.allocated))
    put("spent", money(-row.activity))
    row.available?.let { put("available", money(it)) }
    row.carryover?.takeUnless { it.isZero }?.let { put("carryover", money(it)) }
    row.covered?.takeUnless { it.isZero }?.let {
        if (it.amountMinor > 0) put("covered_by_parent", money(it)) else put("covered_children", money(-it))
    }
    row.expected?.takeUnless { it.isZero }?.let { put("expected", money(it)) }
    if ((row.available?.amountMinor ?: 0L) < 0) put("overspent", true)
    if (archived) put("archived", true)
}

private fun JsonObjectBuilder.putRef(ref: EnvelopeRef) {
    put("id", ref.id.value.toString())
    put("name", ref.name)
    ref.parent?.let { put("parent", it) }
}

// Расчёт ожидаемых доходов молча пропускает суммы без курса.
private suspend fun ToolContext.currenciesWithoutRate(month: YearMonth, main: CurrencyCode): List<CurrencyCode> {
    val rates = get<ExchangeRateRepository>()
    return accounts.observeAccounts(includeArchived = false).first()
        .filter { it.inBudget && it.currency != main }
        .map { it.currency }
        .distinct()
        .filter {
            rates.observeRateOnOrBefore(it, main, month.lastDay).first() == null &&
                rates.observeRateOnOrBefore(main, it, month.lastDay).first() == null
        }
}

private suspend fun ToolContext.allocations(month: YearMonth): Map<CategoryId, Money> =
    get<BudgetRepository>().observeAllocations(month, month).first().associate { it.categoryId to it.amount }

private fun Map<CategoryId, Money>.inMain(ref: EnvelopeRef, main: CurrencyCode): Money {
    val amount = this[ref.id] ?: return Money.zero(main)
    if (amount.currency != main) {
        throw ToolError(
            "Сумма конверта «${ref.name}» задана в ${amount.currency.value}, а не в основной валюте: " +
                "задай новую сумму через set_envelope с mode=set",
        )
    }
    return amount
}

private fun BudgetMonth.Active.available(id: CategoryId): Money =
    envelopes.firstOrNull { it.categoryId == id }?.available?.total ?: Money.zero(mainCurrency)

private fun BudgetMonth.Active.covered(id: CategoryId): Money =
    envelopes.firstOrNull { it.categoryId == id }?.covered?.total ?: Money.zero(mainCurrency)

/** «Свободно» текущего месяца, если правят другой: минус прошлого месяца виден только там. */
private suspend fun ToolContext.otherCurrentMonth(month: YearMonth): BudgetMonth.Active? {
    val current = currentMonth()
    return if (month == current) null else readyMonth(current).month as? BudgetMonth.Active
}

private fun freeNote(label: String, before: Money, after: Money): String? {
    if (after.amountMinor >= 0) return null
    val change = if (before.amountMinor >= 0) "ушло в минус" else "остаётся в минусе"
    return "$label $change: ${money(after)}"
}

/** Состояние до правки. */
private class Before(val month: BudgetMonth.Active, val current: BudgetMonth.Active?, val allocated: Map<CategoryId, Money>)

private suspend fun ToolContext.snapshotBefore(month: BudgetMonth.Active): Before =
    Before(month, otherCurrentMonth(month.month), allocations(month.month))

/**
 * Ответ правки: «Свободно», названные конверты [named] и те, чьё «доступно» изменилось без прямой правки (`indirect`),
 * до и после.
 */
private suspend fun ToolContext.changeResponse(before: Before, named: List<EnvelopeRef>): JsonObject {
    val month = before.month.month
    val main = before.month.mainCurrency
    val after = activeMonth(month)
    val currentAfter = otherCurrentMonth(month)
    val allocatedAfter = allocations(month)

    val refs = envelopeRefs()
    val namedIds = named.map { it.id }.toSet()
    val indirect = (before.month.envelopes + after.envelopes).map { it.categoryId }.distinct()
        .filter { it !in namedIds && before.month.available(it) != after.available(it) }
        .map { refs[it] ?: EnvelopeRef(it, "", null) }
    val touched = named + indirect

    val notes = buildList {
        freeNote("«Свободно»", before.month.free.total, after.free.total)?.let(::add)
        if (before.current != null && currentAfter != null) {
            freeNote("«Свободно» текущего месяца", before.current.free.total, currentAfter.free.total)?.let(::add)
        }
        touched.forEach {
            val covered = after.covered(it.id)
            val grown = covered - Money(maxOf(0L, before.month.covered(it.id).amountMinor), main)
            if (covered.amountMinor > 0 && grown.amountMinor > 0) {
                add("Перерасход «${it.name}» на ${money(grown)} покрыт деньгами «${it.parent}»")
            }
        }
        touched.forEach {
            val available = after.available(it.id)
            if (available.amountMinor < 0 && available.amountMinor < before.month.available(it.id).amountMinor) {
                add("Конверт «${it.name}» в минусе: ${money(available)}")
            }
        }
    }
    return buildJsonObject {
        put("month", month.toString())
        putChange("free", before.month.free.total, after.free.total)
        if (before.current != null && currentAfter != null) {
            putChange("current_free", before.current.free.total, currentAfter.free.total)
        }
        if (notes.isNotEmpty()) putJsonArray("notes") { notes.forEach { add(it) } }
        incomplete(after.warnings, main)?.let { put("incomplete", it) }
        boundedList(
            "envelopes",
            touched.map { ref ->
                buildJsonObject {
                    putRef(ref)
                    if (ref.id !in namedIds) put("indirect", true)
                    putChange(
                        "allocated",
                        before.allocated[ref.id] ?: Money.zero(main),
                        allocatedAfter[ref.id] ?: Money.zero(main),
                    )
                    putChange("available", before.month.available(ref.id), after.available(ref.id))
                }
            },
        )
    }
}

private fun JsonObjectBuilder.putChange(key: String, before: Money, after: Money) = putJsonObject(key) {
    put("before", money(before))
    put("after", money(after))
}

/** «Категория = сумма»; сумма — после последнего `=`, имя может содержать `=`. */
private fun envelopeLine(line: String): Pair<String, String> {
    val at = line.lastIndexOf('=')
    val name = if (at < 0) "" else line.substring(0, at).trim()
    val amount = if (at < 0) "" else line.substring(at + 1).trim()
    if (name.isEmpty() || amount.isEmpty()) throw ToolError("Строка envelopes — в виде «Категория = сумма»")
    return name to amount
}

private val setEnvelope = writeTool(
    name = "set_envelope",
    title = "Распределить по конвертам",
    description = "Задаёт или прибавляет распределённое за месяц по одному или нескольким конвертам одной записью. " +
        "mode=set заменяет сумму, распределённую за этот месяц (это не «доступно»: перенос и расход в неё не входят), " +
        "mode=add прибавляет к ней; повтор add с новым request_id прибавит ещё раз. Деньги берутся из «Свободно» и " +
        "возвращаются в него; «Свободно» может уйти в минус — тогда предупреди пользователя. $CHOOSING",
    destructive = true,
    input = {
        month("month", "Месяц бюджета", required = true)
        choice("mode", listOf(SET, ADD), "set — задать сумму, add — прибавить к уже распределённой", required = true)
        list(
            "envelopes",
            "Строки «Категория = сумма» в основной валюте, например «Еда = 1000»; от 1 до $MAX_ENVELOPES. " +
                "Для set сумма может быть 0, минус нельзя; для add — больше нуля",
            required = true,
        )
    },
) { args ->
    val month = args.requireMonth("month")
    val adding = args.requireChoice("mode") == ADD
    val lines = args.list("envelopes").orEmpty()
    if (lines.isEmpty() || lines.size > MAX_ENVELOPES) throw ToolError("Конвертов за вызов — от 1 до $MAX_ENVELOPES")
    val parsed = lines.map(::envelopeLine)
    guardAmounts {
        val before = activeMonth(month)
        val main = before.mainCurrency
        val entries = parsed.map { (name, amount) -> findEnvelope(name, before) to parseAmount(amount, main, allowZero = !adding) }
        entries.groupBy { it.first.id }.values.firstOrNull { it.size > 1 }?.let {
            throw ToolError("Конверт «${it.first().first.name}» указан дважды")
        }
        val state = snapshotBefore(before)
        val allocated = state.allocated
        val changes = entries.mapNotNull { (ref, amount) ->
            val was = if (adding) allocated.inMain(ref, main) else allocated[ref.id] ?: Money.zero(main)
            val next = if (adding) was + amount else amount
            AllocationChange(ref.id, month, next).takeIf { next != was }
        }
        if (changes.isNotEmpty()) get<BudgetRepository>().setAllocations(changes)
        changeResponse(state, entries.map { it.first })
    }
}

/** Конец перевода; `null` — «Свободно». */
private suspend fun ToolContext.moveEnd(text: String, month: BudgetMonth.Active): EnvelopeRef? {
    val query = normalize(text)
    if (query !in FREE_NAMES) return findEnvelope(text, month)
    if (query != FREE && categories.observeCategories().first().any { !it.isSystem && normalize(it.name) == query }) {
        throw ToolError("Есть и категория с таким именем: укажите free или id категории")
    }
    return null
}

private val moveBetweenEnvelopes = writeTool(
    name = "move_between_envelopes",
    title = "Перевести между конвертами",
    description = "Переводит сумму месяца из одного конверта в другой или из/в «Свободно» (free). Меняется распределённое: " +
        "у источника уменьшается, у получателя растёт; источник может уйти в минус — тогда предупреди пользователя. " +
        "Повтор с новым request_id переведёт ещё раз. $CHOOSING",
    destructive = false,
    input = {
        text("from", "Откуда: конверт или free («Свободно»)", required = true)
        text("to", "Куда: конверт или free («Свободно»)", required = true)
        month("month", "Месяц бюджета", required = true)
        amount("amount", "Сумма в основной валюте, больше нуля", required = true)
    },
) { args ->
    val month = args.requireMonth("month")
    guardAmounts {
        val before = activeMonth(month)
        val main = before.mainCurrency
        val amount = args.requireAmount("amount", main)
        val from = moveEnd(args.requireText("from"), before)
        val to = moveEnd(args.requireText("to"), before)
        if (from?.id == to?.id) throw ToolError("Откуда и куда должны различаться")
        val state = snapshotBefore(before)
        val allocated = state.allocated
        // BudgetService.move переполнение не проверяет.
        from?.let { allocated.inMain(it, main) - amount }
        to?.let { allocated.inMain(it, main) + amount }
        budget.move(from?.id, to?.id, month, amount)
        changeResponse(state, listOfNotNull(from, to))
    }
}

/** Инструменты бюджета (A4). */
internal val budgetTools: List<ConnectorTool> = listOf(getBudget, setEnvelope, moveBetweenEnvelopes)
