package app.moneta.connector.operations

import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.BudgetWarning
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.uuid.Uuid

internal const val DONE = "done"
internal const val PLANNED = "planned"
internal const val DELETED = "deleted"

internal const val UNCATEGORIZED_NAME = "Без категории"
private const val FREE_NAME = "Свободные"
private const val GONE = "(удалено)"

/** Меньше предела [cleanText]: длинный комментарий правки чистится по частям и не обрезается. */
private const val COMMENT_PART = 200
private const val MAX_COMMENT_SHOWN = 2_000

/** Счёт глазами ответа; удалённые нужны удалённым операциям. */
internal class AccountInfo(val name: String, val currency: CurrencyCode)

/** Справочники семьи по id — на один вызов. */
internal class Directory(
    val accounts: Map<AccountId, AccountInfo>,
    val categories: Map<CategoryId, Category>,
    val payees: Map<PayeeId, Payee>,
    val tags: Map<TagId, Tag>,
    private val goals: Map<SavingsGoalId, SavingsGoal>,
    private val goalOf: Map<OperationId, SavingsGoalId>,
) {
    private val categoryNames = categories.mapValues { it.value.name }

    fun accountName(id: AccountId): String = cleanText(accounts[id]?.name ?: GONE)

    fun payeeName(id: PayeeId): String = cleanText(payees[id]?.name ?: GONE)

    fun tagName(id: TagId): String = cleanText(tags[id]?.name ?: GONE)

    fun categoryName(id: CategoryId): String =
        if (id == CategoryId.UNCATEGORIZED) {
            UNCATEGORIZED_NAME
        } else {
            cleanText(categories[id]?.let { categoryPath(it, categoryNames) } ?: GONE)
        }

    fun money(id: AccountId, minor: Long): Money = Money(minor, accounts.getValue(id).currency)

    /** Цель, деньги которой меняет операция. Связь с целью чужого счёта осталась от прежнего счёта и ничего не меняет. */
    fun goal(operation: Operation): SavingsGoal? =
        goalOf[operation.id]?.let(goals::get)?.takeIf { it.accountId in operation.details.accountIds() }
}

internal suspend fun ToolContext.directory(): Directory = Directory(
    accounts = query { syncQueries.allAccounts().executeAsList() }
        .associate { AccountId(Uuid.parse(it.id)) to AccountInfo(it.name, CurrencyCode(it.currency)) },
    categories = categories.observeCategories().first().associateBy { it.id },
    payees = payees.observePayees().first().associateBy { it.id },
    tags = tags.observeTags().first().associateBy { it.id },
    goals = goals.observeGoals().first().associateBy { it.id },
    goalOf = goals.observeMoves().first().mapNotNull { move -> move.operationId?.let { it to move.goalId } }.toMap(),
)

/** Операция для ответа: обычная, запланированная (под id правила) или удалённая. */
internal class Shown(val operation: Operation, val status: String) {
    val id: Uuid get() = operation.id.value
}

/** `null` — показывать нечего: регулярный платёж, удалённое правило или уже проведённая запланированная. */
internal fun ToolContext.shownOf(stored: Stored?): Shown? = when (stored) {
    is Stored.Live -> Shown(stored.operation, if (stored.operation.date > today()) PLANNED else DONE)
    is Stored.Deleted -> Shown(stored.operation, DELETED)
    is Stored.Planned -> Shown(stored.rule.asOperation(stored.date), PLANNED)
    is Stored.Skipped -> Shown(stored.rule.asOperation(stored.date), DELETED)
    is Stored.Posted, is Stored.Repeating, Stored.RuleDeleted, null -> null
}

/** [raw] сравнивается в «было → стало»: одинаковые имена и обрезанные тексты не прячут правку. */
internal class Field(val raw: Any?, val json: JsonElement)

/** Поля операции по порядку ответа; пустых нет. */
internal fun Directory.fieldsOf(shown: Shown, fullComment: Boolean): Map<String, Field> = buildMap {
    val operation = shown.operation
    val details = operation.details
    fun text(name: String, raw: Any, value: String) = put(name, Field(raw, JsonPrimitive(value)))
    fun account(name: String, id: AccountId) = text(name, id, accountName(id))
    fun amount(name: String, value: Money) = text(name, value, money(value))

    text("status", shown.status, shown.status)
    text("kind", details.kind, details.kind.label)
    text("date", operation.date, operation.date.toString())
    when (details) {
        is OperationDetails.Expense -> {
            amount("amount", money(details.accountId, details.amountMinor))
            account("account", details.accountId)
        }
        is OperationDetails.Income -> {
            amount("amount", money(details.accountId, details.amountMinor))
            account("account", details.accountId)
        }
        is OperationDetails.Transfer -> {
            amount("amount", money(details.fromAccountId, details.fromAmountMinor))
            account("account", details.fromAccountId)
            account("to_account", details.toAccountId)
            amount("to_amount", money(details.toAccountId, details.toAmountMinor))
        }
        is OperationDetails.Debt -> {
            amount("amount", money(details.accountId, details.amountMinor))
            account("account", details.accountId)
            text("debt_direction", details.direction, details.direction.name.lowercase())
        }
    }
    details.categoryId()?.let { text("category", it, categoryName(it)) }
    details.payeeId()?.let { text("payee", it, payeeName(it)) }
    operation.comment?.let { text("comment", it, if (fullComment) longText(it) else cleanText(it)) }
    val liveTags = operation.tagIds.mapNotNull(tags::get)
    if (liveTags.isNotEmpty()) {
        val names = buildJsonArray { liveTags.map { cleanText(it.name) }.sorted().forEach { add(it) } }
        put("tags", Field(liveTags.map { it.id }.toSet(), names))
    }
    val (original, source) = originalOf(details)
    original?.let { amount("original", it) }
    goal(operation)?.let { text("goal", it.id, cleanText(it.name)) }
    if (operation.reconciled) put("reconciled", Field(true, JsonPrimitive(true)))
    if (isRefund(details)) put("refund", Field(true, JsonPrimitive(true)))
    if (source != null && source != ConversionSource.MANUAL && source != ConversionSource.IMPORT) {
        put("amount_estimated", Field(true, JsonPrimitive(true)))
    }
}

internal fun originalOf(details: OperationDetails): Pair<Money?, ConversionSource?> = when (details) {
    is OperationDetails.Expense -> details.original to details.conversionSource
    is OperationDetails.Income -> details.original to details.conversionSource
    is OperationDetails.Transfer, is OperationDetails.Debt -> null to null
}

private fun Directory.isRefund(details: OperationDetails) =
    details is OperationDetails.Income && categories[details.categoryId]?.kind == CategoryKind.EXPENSE

private fun longText(text: String): String {
    val clean = text.take(MAX_COMMENT_SHOWN).chunked(COMMENT_PART).joinToString("", transform = ::cleanText)
    return if (text.length > MAX_COMMENT_SHOWN) "$clean…" else clean
}

/** Поля, которые правка меняет сама по себе; остальные следуют из них. */
private val COMPARED = listOf(
    "status", "kind", "date", "amount", "account", "to_account", "to_amount", "debt_direction", "category", "payee", "comment",
    "tags", "original", "goal", "reconciled",
)

internal fun JsonObjectBuilder.putChanged(was: Map<String, Field>, now: Map<String, Field>) = putJsonObject("changed") {
    for (name in COMPARED) {
        if (was[name]?.raw == now[name]?.raw) continue
        putJsonObject(name) {
            put("was", was[name]?.json ?: JsonNull)
            put("now", now[name]?.json ?: JsonNull)
        }
    }
}

/** Куда в бюджете попала операция. */
internal sealed interface BudgetPlace {
    data class Envelope(val categoryId: CategoryId) : BudgetPlace
    data object Free : BudgetPlace
    data class MissingRate(val currency: CurrencyCode) : BudgetPlace
    data object BeforeStart : BudgetPlace
    data object None : BudgetPlace
    data object NotConfigured : BudgetPlace
}

private suspend fun ToolContext.budgetMonth(month: YearMonth): BudgetMonth? =
    (budget.observeMonth(month).first() as? BudgetSnapshot.Ready)?.month

/** Место берётся из готового расчёта по id операции: правила бюджета здесь не повторяются. */
internal suspend fun ToolContext.budgetPlace(operation: Operation): BudgetPlace {
    fun List<BreakdownLine>.has() = any { it is BreakdownLine.OperationLine && it.operationId == operation.id }
    return when (val month = budgetMonth(operation.date.yearMonth)) {
        null -> BudgetPlace.NotConfigured
        is BudgetMonth.BeforeStart -> BudgetPlace.BeforeStart
        is BudgetMonth.Active -> month.envelopes.firstOrNull { it.activity.lines.has() }?.let { BudgetPlace.Envelope(it.categoryId) }
            ?: BudgetPlace.Free.takeIf { month.free.lines.has() }
            ?: month.warnings.filterIsInstance<BudgetWarning.MissingRateForOperation>()
                .firstOrNull { it.operationId == operation.id }?.let { BudgetPlace.MissingRate(it.currency) }
            ?: BudgetPlace.None
    }
}

/** Остаток конверта сейчас; у опустевшего после удаления конверта строки в расчёте уже нет. */
private suspend fun ToolContext.budgetJson(place: BudgetPlace, month: YearMonth, directory: Directory): JsonObject? {
    val active = budgetMonth(month) as? BudgetMonth.Active ?: return null
    val (name, available) = when (place) {
        is BudgetPlace.Envelope -> directory.categoryName(place.categoryId) to
            (active.envelopes.firstOrNull { it.categoryId == place.categoryId }?.available?.total ?: Money.zero(active.mainCurrency))
        BudgetPlace.Free -> FREE_NAME to active.free.total
        else -> return null
    }
    return buildJsonObject {
        put("envelope", name)
        put("month", month.toString())
        put("available", money(available))
        if (place is BudgetPlace.Envelope && available.amountMinor < 0) put("overspent", true)
    }
}

private fun budgetNote(place: BudgetPlace): String? = when (place) {
    is BudgetPlace.MissingRate -> "Нет курса ${place.currency.value}: операция пока не вошла в бюджет"
    BudgetPlace.BeforeStart -> "Месяц до начала бюджета"
    BudgetPlace.None -> "Бюджет не меняется"
    is BudgetPlace.Envelope, BudgetPlace.Free, BudgetPlace.NotConfigured -> null
}

/**
 * Ответ пишущего инструмента. [place] — `null` у операций, которых нет в бюджете: запланированных и удалённых раньше.
 * [was] — прежние поля правимой операции.
 */
internal suspend fun ToolContext.operationResponse(
    shown: Shown,
    place: BudgetPlace?,
    notes: List<String> = emptyList(),
    created: List<String> = emptyList(),
    was: Map<String, Field>? = null,
    previousId: Uuid? = null,
    directory: Directory? = null,
): JsonObject {
    val names = directory ?: directory()
    val fields = names.fieldsOf(shown, fullComment = true)
    val budgetJson = place?.let { budgetJson(it, shown.operation.date.yearMonth, names) }
    val allNotes = notes + listOfNotNull(place?.let(::budgetNote))
    return buildJsonObject {
        put("id", shown.id.toString())
        if (previousId != null) put("previous_id", previousId.toString())
        fields.forEach { (name, field) -> put(name, field.json) }
        if (budgetJson != null) put("budget", budgetJson)
        if (was != null) putChanged(was, fields)
        if (created.isNotEmpty()) putJsonArray("created") { created.forEach { add(it) } }
        if (allNotes.isNotEmpty()) putJsonArray("notes") { allNotes.forEach { add(it) } }
    }
}

/** Место операции [shown] в бюджете; у запланированной и удалённой его нет. */
internal suspend fun ToolContext.placeOf(shown: Shown): BudgetPlace? =
    if (shown.status == DONE) budgetPlace(shown.operation) else null
