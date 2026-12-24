package app.moneta.connector.operations

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.Candidate
import app.moneta.connector.tool.InputBuilder
import app.moneta.connector.tool.Noun
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.match
import app.moneta.connector.tool.normalize
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.tag.Tag
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import java.math.BigDecimal
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val MAX_AMOUNT_CHARS = 30
private val AMOUNT = Regex("""[0-9]+(\.[0-9]+)?""")
private val FAR_FUTURE = LocalDate(2999, 12, 31)

private val ACCOUNT = Noun("счетов", "счёта", "Счёт", "в архиве")
private val CATEGORY = Noun("категорий", "категории", "Категория", "в архиве")
private val TAG = Noun("меток", "метки", "Метка", "в архиве")

internal fun InputBuilder.operationFilters() {
    text("text", "Слово или сумма: ищется в комментарии, получателе, категории, счёте, метке")
    date("from", "Начало периода, включительно")
    date("to", "Конец периода, включительно")
    text("account", "Счёт, можно архивный: имя, его часть или id. Перевод находится по любому из двух счетов")
    text("category", "Категория, можно архивная: имя, его часть, «Родитель / Имя» или id. С подкатегориями")
    text("payee", "Получатель или человек долга: имя, его часть или id")
    text("tag", "Метка: имя, его часть или id")
    choice("kind", OperationKind.entries.map { it.label }, "Вид операции")
    amount("min_amount", "Сумма не меньше. Число в валюте счёта операции, без пересчёта валют")
    amount("max_amount", "Сумма не больше. Число в валюте счёта операции, без пересчёта валют")
}

/** Все условия действуют вместе; незаданное не ограничивает. */
internal class OperationQuery(
    private val directory: Directory,
    private val text: TextSearch?,
    val from: LocalDate?,
    val to: LocalDate?,
    val account: Account?,
    val category: Category?,
    private val payee: Payee?,
    private val tag: Tag?,
    val kind: OperationKind?,
    private val min: BigDecimal?,
    private val max: BigDecimal?,
) {
    /** Категория с подкатегориями, как в ленте. */
    private val categoryIds: Set<CategoryId>? = category?.let { chosen ->
        directory.categories.values.filter { it.id == chosen.id || it.parentId == chosen.id }.mapTo(mutableSetOf()) { it.id }
    }

    fun accepts(operation: Operation): Boolean {
        val details = operation.details
        return (from == null || operation.date >= from) && (to == null || operation.date <= to) &&
            (kind == null || details.kind == kind) &&
            (account == null || account.id in details.accountIds()) &&
            (categoryIds == null || details.categoryId() in categoryIds) &&
            (payee == null || details.payeeId() == payee.id) &&
            (tag == null || tag.id in operation.tagIds) &&
            (min == null && max == null || directory.amountsOf(operation).any(::inRange)) &&
            (text == null || text.matches(operation, directory))
    }

    /** Обе границы — к одной и той же сумме. */
    private fun inRange(money: Money): Boolean {
        val amount = BigDecimal(money.toDecimalString())
        return (min == null || amount >= min) && (max == null || amount <= max)
    }
}

/** Все суммы операции: обе стороны перевода и сумма покупки в её валюте. */
private fun Directory.amountsOf(operation: Operation): List<Money> = when (val details = operation.details) {
    is OperationDetails.Expense -> listOfNotNull(money(details.accountId, details.amountMinor), details.original)
    is OperationDetails.Income -> listOfNotNull(money(details.accountId, details.amountMinor), details.original)
    is OperationDetails.Transfer ->
        listOf(money(details.fromAccountId, details.fromAmountMinor), money(details.toAccountId, details.toAmountMinor))
    is OperationDetails.Debt -> listOf(money(details.accountId, details.amountMinor))
}

/** Поиск ленты приложения (`FeedSearch`), но «ё» и «е» — одна буква: ненайденная операция — повод записать дубль. */
internal class TextSearch private constructor(private val text: String, private val wholeUnits: Long?) {

    fun matches(operation: Operation, directory: Directory): Boolean =
        textOf(operation, directory).any { text in normalize(it) } ||
            wholeUnits != null && directory.amountsOf(operation).any { whole(it) == wholeUnits }

    private fun textOf(operation: Operation, directory: Directory): List<String> = buildList {
        val details = operation.details
        operation.comment?.let(::add)
        operation.tagIds.mapNotNullTo(this) { directory.tags[it]?.name }
        details.payeeId()?.let { directory.payees[it]?.name }?.let(::add)
        details.categoryId()?.let(directory.categories::get)?.let { category ->
            add(category.name)
            category.parentId?.let(directory.categories::get)?.let { add(it.name) }
        }
        details.accountIds().mapNotNullTo(this) { directory.accounts[it]?.name }
    }

    private fun whole(money: Money): Long {
        var divisor = 1L
        repeat(CurrencyMinorUnits.of(money.currency)) { divisor *= 10 }
        return money.amountMinor / divisor
    }

    companion object {
        private val SPACES = Regex("[\\s\\u00A0\\u2006\\u2009\\u202F\\u2060]")
        private val NUMBER = Regex("\\d+([.,]\\d*)?")

        fun of(query: String): TextSearch? {
            val text = normalize(query).ifEmpty { return null }
            val compact = query.replace(SPACES, "")
            val whole = if (NUMBER.matches(compact)) compact.takeWhile { it.isDigit() }.toLongOrNull() else null
            return TextSearch(text, whole)
        }
    }
}

private fun limitOf(args: Args, name: String): BigDecimal? = args.text(name)?.let { text ->
    if (text.length > MAX_AMOUNT_CHARS || !AMOUNT.matches(text)) {
        throw ToolError("Параметр «$name» — число вида 1200 или 1200.50, без пробелов и знака")
    }
    BigDecimal(text)
}

/** Счета, категории и метки ищутся вместе с архивными: история у них есть. */
internal suspend fun ToolContext.operationQuery(args: Args, directory: Directory): OperationQuery {
    val from = args.date("from")
    val to = args.date("to")
    if (from != null && to != null && from > to) throw ToolError("Начало периода позже конца: $from и $to")
    val min = limitOf(args, "min_amount")
    val max = limitOf(args, "max_amount")
    if (min != null && max != null && min > max) throw ToolError("min_amount больше max_amount")
    val names = directory.categories.mapValues { it.value.name }
    return OperationQuery(
        directory = directory,
        text = args.text("text")?.let(TextSearch::of),
        from = from,
        to = to,
        account = args.text("account")?.let { text ->
            match(text, ACCOUNT, accounts.observeAccounts().first().map { Candidate(it, it.id.value.toString(), it.name) }).orFail()
        },
        category = args.text("category")?.let { text ->
            val candidates = directory.categories.values.filterNot { it.isSystem }.map { category ->
                val path = categoryPath(category, names)
                Candidate(
                    category, category.id.value.toString(), path,
                    names = listOf(normalize(category.name), normalize(path)),
                    partial = normalize(if ('/' in text) path else category.name),
                )
            }
            match(text, CATEGORY, candidates).orFail()
        },
        payee = args.text("payee")?.let { lookup.payee(it).orFail() },
        tag = args.text("tag")?.let { text ->
            match(text, TAG, directory.tags.values.map { Candidate(it, it.id.value.toString(), it.name) }).orFail()
        },
        kind = args.choice("kind")?.let { OperationKind.valueOf(it.uppercase()) },
        min = min,
        max = max,
    )
}

/** Найденная операция; запланированная лежит под id своего правила. */
internal class Found(val operation: Operation, val status: String, val deletedAt: Instant? = null)

private val NEWEST_FIRST =
    compareByDescending<Found> { it.operation.date }.thenByDescending { it.operation.meta.createdAt }
        .thenByDescending { it.operation.id.value.toString() }

/** «Найдено» ленты: операции не позже сегодня, новые первыми. */
internal suspend fun ToolContext.doneOperations(query: OperationQuery): List<Found> =
    operations.observeOperations().first().filter { it.date <= today() && query.accepts(it) }
        .map { Found(it, DONE) }.sortedWith(NEWEST_FIRST)

/** Разовые правила, включая просроченные, и живые операции с будущей датой; ближайшие первыми. */
internal suspend fun ToolContext.plannedOperations(query: OperationQuery): List<Found> {
    val rules = recurring.observeRecurringOperations().first().filter { it.isOneTime }
    val waiting = RecurringPlan.expected(rules, recurring.observeHandled().first(), FAR_FUTURE).map { it.rule.asOperation(it.date) }
    val future = operations.observeOperations().first().filter { it.date > today() }
    return (waiting + future).filter(query::accepts).map { Found(it, PLANNED) }.sortedWith(NEWEST_FIRST.reversed())
}

/** Удалённые операции и пропущенные запланированные; удалённые последними — первыми. */
internal suspend fun ToolContext.deletedOperations(query: OperationQuery): List<Found> {
    val rules = recurring.observeRecurringOperations().first()
    val ruleIds = rules.mapTo(mutableSetOf()) { it.id.value.toString() }
    val operations = query {
        val tags = syncQueries.allOperationTags().executeAsList().groupBy({ it.operation_id }, { it.tag_id })
        // Операция, перенесённая в будущее, удалена, но живёт правилом с тем же id.
        syncQueries.allOperations().executeAsList().filter { it.deleted_at != null && it.id !in ruleIds }
            .map { it.toOperation(tags[it.id].orEmpty()) }
    }
    val handled = recurring.observeHandled().first()
    val skipped = rules.filter { it.isOneTime }.mapNotNull { rule ->
        val state = occurrenceOf(rule, handled) as? Stored.Skipped ?: return@mapNotNull null
        val key = state.date.toDbDate()
        val at = query { recurringOccurrenceQueries.selectByKey(rule.id.value.toString(), key).executeAsOne().updated_at }
        Found(rule.asOperation(state.date), DELETED, Instant.fromEpochMilliseconds(at))
    }
    return (operations.map { Found(it, DELETED, it.meta.deletedAt) } + skipped).filter { query.accepts(it.operation) }
        .sortedWith(compareByDescending<Found> { it.deletedAt }.thenByDescending { it.operation.id.value.toString() })
}

/** Id операций отбора — чтобы выбрать их потоки в аналитике. */
internal fun List<Found>.ids(): Set<Uuid> = mapTo(mutableSetOf()) { it.operation.id.value }
