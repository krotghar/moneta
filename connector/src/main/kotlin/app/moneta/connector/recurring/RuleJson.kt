package app.moneta.connector.recurring

import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.firstDates
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal const val MAX_AWAITING = 10
private const val UPCOMING = 3

internal val WEEKDAYS: Map<String, DayOfWeek> = DayOfWeek.entries.associateBy { it.name.take(3).lowercase() }

/** Имена вокруг правил и обработанные даты на момент ответа. */
internal class RuleView(
    private val accounts: Map<AccountId, Account>,
    private val categories: Map<CategoryId, String>,
    private val payees: Map<PayeeId, String>,
    private val handled: Set<OccurrenceKey>,
    private val today: LocalDate,
) {
    /** Как в приложении: самая ранняя дата, которую ещё ждут, просроченная — раньше будущих. */
    fun nextDue(rule: RecurringOperation): LocalDate? = RecurringPlan.nextDue(rule, handled, today)

    fun awaiting(rule: RecurringOperation): List<LocalDate> = RecurringPlan.expected(listOf(rule), handled, today).map { it.date }

    private fun upcoming(rule: RecurringOperation): List<LocalDate> {
        val from = maxOf(rule.rule.startDate, rule.trackFrom ?: rule.rule.startDate, today.plus(1, DateTimeUnit.DAY))
        val handledAhead = handled.count { it.recurringOperationId == rule.id && it.date >= from }
        return rule.rule.firstDates(from, UPCOMING + handledAhead).filter { OccurrenceKey(rule.id, it) !in handled }.take(UPCOMING)
    }

    fun json(rule: RecurringOperation): JsonObject = buildJsonObject {
        put("id", rule.id.value.toString())
        details(rule.details)
        rule.comment?.let { put("comment", cleanText(it)) }
        if (rule.isOneTime) put("one_time", true) else schedule(rule)
        val next = nextDue(rule)
        put("status", if (next == null) "ended" else "active")
        put("next_date", next?.toString())
        val waiting = awaiting(rule)
        if (waiting.isNotEmpty()) {
            put("awaiting_count", waiting.size)
            putJsonArray("awaiting") { waiting.take(MAX_AWAITING).forEach { add(it.toString()) } }
        }
        putJsonArray("next_dates") { upcoming(rule).forEach { add(it.toString()) } }
    }

    private fun JsonObjectBuilder.details(details: OperationDetails) {
        put("kind", details.kind.name.lowercase())
        when (details) {
            is OperationDetails.Expense -> single(details.accountId, details.amountMinor, details.categoryId, details.payeeId)
            is OperationDetails.Income -> single(details.accountId, details.amountMinor, details.categoryId, details.payeeId)
            is OperationDetails.Debt -> {
                single(details.accountId, details.amountMinor, details.categoryId, details.counterpartyId)
                put("debt_direction", if (details.direction == DebtDirection.GIVEN) "given" else "received")
            }
            is OperationDetails.Transfer -> {
                single(details.fromAccountId, details.fromAmountMinor, details.categoryId, null)
                put("to_account", accountName(details.toAccountId))
                put("to_amount", amount(details.toAccountId, details.toAmountMinor))
            }
        }
    }

    private fun JsonObjectBuilder.single(account: AccountId, minor: Long, category: CategoryId?, payee: PayeeId?) {
        put("amount", amount(account, minor))
        put("account", accountName(account))
        category?.let { put("category", categories[it]?.let(::cleanText)) }
        payee?.let { put("payee", payees[it]?.let(::cleanText)) }
    }

    private fun JsonObjectBuilder.schedule(rule: RecurringOperation) = putJsonObject("schedule") {
        val schedule = rule.rule
        put("unit", schedule.unit.name.lowercase())
        put("step", schedule.step)
        if (schedule.weekdays.isNotEmpty()) {
            putJsonArray("weekdays") { WEEKDAYS.filterValues { it in schedule.weekdays }.keys.forEach { add(it) } }
        }
        schedule.monthDay?.let { put("month_day", it) }
        put("start_date", schedule.startDate.toString())
        schedule.endDate?.let { put("end_date", it.toString()) }
        schedule.count?.let { put("count", it) }
    }

    private fun accountName(id: AccountId): String? = accounts[id]?.let { cleanText(it.name) }

    private fun amount(id: AccountId, minor: Long): String? = accounts[id]?.let { money(Money(minor, it.currency)) }
}

internal suspend fun ToolContext.ruleView(): RuleView {
    val all = categories.observeCategories().first()
    val names = all.associate { it.id to it.name }
    return RuleView(
        accounts.observeAccounts().first().associateBy { it.id },
        all.associate { category -> category.id to (category.parentId?.let(names::get)?.let { "$it / ${category.name}" } ?: category.name) },
        payees.observePayees().first().associate { it.id to it.name },
        get<RecurringOperationRepository>().observeHandled().first(),
        today(),
    )
}
