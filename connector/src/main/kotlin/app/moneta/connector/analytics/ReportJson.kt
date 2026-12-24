package app.moneta.connector.analytics

import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.CategoryDelta
import app.moneta.core.analytics.report.Delta
import app.moneta.core.analytics.report.DeltaHint
import app.moneta.core.analytics.report.IncomeExpense
import app.moneta.core.analytics.report.TopOperation
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong

/** Имена записей для отчётов, вместе с архивными. */
internal class ReportNames(
    private val accounts: Map<AccountId, String>,
    private val categories: Map<CategoryId, String>,
    private val payees: Map<PayeeId, String>,
) {
    fun account(id: AccountId): String? = accounts[id]?.let(::cleanText)

    fun category(id: CategoryId?): String? =
        if (id == null || id == CategoryId.UNCATEGORIZED) "Без категории" else categories[id]?.let(::cleanText)

    fun payee(id: PayeeId?): String? = if (id == null) null else payees[id]?.let(::cleanText)
}

internal suspend fun ToolContext.reportNames(): ReportNames {
    val all = categories.observeCategories().first()
    val names = all.associate { it.id to it.name }
    return ReportNames(
        accounts.observeAccounts().first().associate { it.id to it.name },
        all.associate { category -> category.id to (category.parentId?.let(names::get)?.let { "$it / ${category.name}" } ?: category.name) },
        payees.observePayees().first().associate { it.id to it.name },
    )
}

/** Имя и id: по id находится и архивная. У «Без категории» id нет. */
internal fun JsonObjectBuilder.putCategory(names: ReportNames, id: CategoryId) {
    if (id != CategoryId.UNCATEGORIZED) put("id", id.value.toString())
    put("category", names.category(id))
}

/** Доля в процентах с одним знаком. */
internal fun percent(ratio: Double): Double = (ratio * 1000).roundToLong() / 10.0

internal fun JsonObjectBuilder.putDelta(delta: Delta?) {
    if (delta == null) return
    put("before", money(delta.base))
    put("diff", money(delta.diff))
    delta.ratio?.let { put("diff_percent", percent(it)) }
    if (delta.isNew) put("new", true)
}

internal fun IncomeExpense.json(): JsonObject = buildJsonObject {
    put("income", money(income))
    put("expense", money(expense))
    put("saved", money(savings))
    savingsRate?.let { put("saved_percent", percent(it)) }
    put("moved_to_savings", money(savingsTransfers))
}

internal fun CategoryDelta.json(names: ReportNames): JsonObject = buildJsonObject {
    putCategory(names, categoryId)
    put("amount", money(delta.current))
    putDelta(delta)
    (hint as? DeltaHint.PriceIncrease)?.let { put("subscription_price_rose_since", it.since.toString()) }
}

internal fun TopOperation.json(names: ReportNames): JsonObject = buildJsonObject {
    put("id", flow.operationId.value.toString())
    put("date", flow.date.toString())
    put("amount", money(flow.amount))
    if (flow.original.currency != flow.amount.currency) put("original", money(flow.original))
    put("category", names.category(flow.categoryId))
    names.payee(flow.payeeId)?.let { put("payee", it) }
    flow.comment?.let { put("comment", cleanText(it)) }
    put("account", names.account(flow.accountId))
    flow.counterAccountId?.let { put("to_account", names.account(it)) }
    share?.let { put("share_percent", percent(it)) }
    if (flow.isSavingsTransfer) put("moved_to_savings", true)
    if (flow.recurring != null) put("recurring", true)
}

/**
 * Что не вошло в цифры из-за отсутствия курса: операции в [dates] (вместе с базой сравнения); `null` — отчёт считает
 * только остатки.
 */
internal fun JsonObjectBuilder.putIncomplete(book: AnalyticsBook, dates: ClosedRange<LocalDate>?, reportWarnings: List<AnalyticsWarning> = emptyList()) {
    val operations = book.warnings.filterIsInstance<AnalyticsWarning.MissingRate>().filter { dates != null && it.date in dates }
    val balances = reportWarnings.filterIsInstance<AnalyticsWarning.MissingBalanceRate>()
    if (operations.isEmpty() && balances.isEmpty()) return
    val days = operations.map { it.date } + balances.map { it.date }
    putJsonObject("incomplete") {
        put("message", "Цифры неполные: нет курса, и эти суммы не вошли. Скажи об этом человеку.")
        putJsonArray("currencies") { (operations + balances).map { it.currency.value }.distinct().sorted().forEach { add(it) } }
        if (operations.isNotEmpty()) put("operations", operations.size)
        if (balances.isNotEmpty()) put("accounts", balances.map { it.accountId }.distinct().size)
        put("first_date", days.min().toString())
        put("last_date", days.max().toString())
    }
}
