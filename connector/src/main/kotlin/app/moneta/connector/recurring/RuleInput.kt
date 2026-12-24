package app.moneta.connector.recurring

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.Match
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.normalize
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.firstDates
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

private const val MAX_STEP = 999
private const val MAX_COUNT = 999
private const val MAX_SIMILAR = 10
private val EARLIEST = LocalDate(2000, 1, 1)
private val EXPENSE_KINDS = setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
private val INCOME_KINDS = setOf(CategoryKind.INCOME, CategoryKind.BOTH)

/** Получатель из параметров; нового заводят только после всех проверок. */
internal sealed interface PayeeChoice {
    data class Known(val id: PayeeId?) : PayeeChoice
    data class New(val name: String) : PayeeChoice
}

internal class DetailsDraft(val payee: PayeeChoice, val build: (PayeeId?) -> OperationDetails)

/** Детали правила из параметров поверх [old]; без [old] — новое правило вида [kind]. */
internal class RuleDetails(private val context: ToolContext, private val args: Args, private val kind: String, private val old: OperationDetails?) {

    suspend fun draft(): DetailsDraft {
        if (kind != "transfer") reject("для перевода", "to_account", "to_amount")
        if (kind != "debt") reject("для долга", "debt_direction")
        if (kind == "transfer") reject("не для перевода", "payee", "new_payee")
        return when (kind) {
            "transfer" -> transfer()
            "debt" -> debt()
            else -> plain()
        }
    }

    private suspend fun plain(): DetailsDraft {
        val income = kind == "income"
        val account = account("account", old?.account())
        val amount = amount(account)
        val kinds = if (income) INCOME_KINDS else EXPENSE_KINDS
        val category = category(kinds, kinds)
        val payee = payee(old?.payee())
        return DetailsDraft(payee) { id ->
            if (income) {
                OperationDetails.Income(account.id, amount.amountMinor, category, id)
            } else {
                OperationDetails.Expense(account.id, amount.amountMinor, category, id)
            }
        }
    }

    private suspend fun debt(): DetailsDraft {
        val was = old as? OperationDetails.Debt
        val direction = when (args.choice("debt_direction")) {
            "given" -> DebtDirection.GIVEN
            "received" -> DebtDirection.RECEIVED
            else -> was?.direction ?: throw ToolError("Для долга нужен debt_direction: given — я даю, received — я беру или мне возвращают")
        }
        val account = account("account", old?.account())
        val amount = amount(account)
        val oldKinds = was?.let { debtKinds(it.direction, byId(it.accountId)) }
        val category = category(debtKinds(direction, account), oldKinds)
        val payee = payee(was?.counterpartyId)
        if (payee == PayeeChoice.Known(null)) throw ToolError("Для долга нужен payee — человек")
        return DetailsDraft(payee) { id -> OperationDetails.Debt(account.id, amount.amountMinor, direction, requireNotNull(id), category) }
    }

    private suspend fun transfer(): DetailsDraft {
        val was = old as? OperationDetails.Transfer
        val from = account("account", was?.fromAccountId)
        val to = account("to_account", was?.toAccountId)
        if (from.id == to.id) throw ToolError("Перевод — между разными счетами")
        val amount = amount(from)
        val toAmount = if (from.currency == to.currency) {
            val given = args.amount("to_amount", to.currency)
            if (given != null && given != amount) throw ToolError("Счета в одной валюте: to_amount не нужен")
            amount
        } else {
            val kept = was?.takeIf { !args.has("amount") && byId(it.toAccountId).currency == to.currency && byId(it.fromAccountId).currency == from.currency }
            args.amount("to_amount", to.currency) ?: kept?.let { Money(it.toAmountMinor, to.currency) }
                ?: throw ToolError("Счета в разных валютах: задай amount в ${from.currency.value} и to_amount в ${to.currency.value}")
        }
        val oldKinds = was?.let { transferKinds(byId(it.fromAccountId), byId(it.toAccountId)) }
        val category = category(transferKinds(from, to), oldKinds)
        return DetailsDraft(PayeeChoice.Known(null)) {
            OperationDetails.Transfer(from.id, amount.amountMinor, to.id, toAmount.amountMinor, category)
        }
    }

    // Как в форме приложения: категория — у перевода из бюджета наружу и у выданного с бюджетного счёта долга.
    private fun transferKinds(from: Account, to: Account) = if (from.inBudget && !to.inBudget) EXPENSE_KINDS else emptySet()

    private fun debtKinds(direction: DebtDirection, account: Account) =
        if (direction == DebtDirection.GIVEN && account.inBudget) EXPENSE_KINDS else emptySet()

    private fun reject(where: String, vararg names: String) {
        names.firstOrNull(args::has)?.let { throw ToolError("Параметр «$it» — только $where") }
    }

    private suspend fun byId(id: AccountId): Account =
        context.accounts.observeAccounts().first().firstOrNull { it.id == id } ?: throw ToolError("Счёт правила удалён: задай другой")

    private suspend fun account(name: String, current: AccountId?): Account {
        if (!args.has(name) && current != null) return byId(current)
        val account = context.lookup.account(args.requireText(name)).whole({ it.name }, { it.id.value })
        if (account.archived) throw ToolError("Счёт «${cleanText(account.name)}» в архиве")
        return account
    }

    private suspend fun amount(account: Account): Money {
        val currency = account.currency
        if (args.has("amount") || old == null) return args.requireAmount("amount", currency)
        if (byId(old.account()).currency != currency) throw ToolError("Новый счёт в другой валюте: задай amount в ${currency.value}")
        return Money(old.amountMinor(), currency)
    }

    /** Не переданная категория остаётся, пока её допускают новые счета. */
    private suspend fun category(allowed: Set<CategoryKind>, before: Set<CategoryKind>?): CategoryId? {
        if (!args.has("category")) return old?.category()?.takeIf { allowed == before }
        val text = args.text("category") ?: return null
        if (allowed.isEmpty()) throw ToolError("Здесь категории не бывает: она есть у перевода из бюджета на счёт вне бюджета и у выданного с бюджетного счёта долга")
        val category = context.lookup.category(text).whole({ it.name }, { it.id.value })
        val name = cleanText(category.name)
        if (category.archived) throw ToolError("Категория «$name» в архиве")
        if (category.kind !in allowed) {
            throw ToolError(if (CategoryKind.EXPENSE in allowed) "«$name» — категория доходов" else "«$name» — категория расходов")
        }
        return category.id
    }

    private suspend fun payee(current: PayeeId?): PayeeChoice {
        val text = args.text("payee")
        if (text == null) {
            if (args.has("new_payee")) throw ToolError("new_payee — только вместе с payee")
            return PayeeChoice.Known(current.takeUnless { args.has("payee") })
        }
        val match = context.lookup.payee(text)
        val exact = when (match) {
            is Match.Found -> match.exact
            is Match.Ambiguous -> match.items.any { normalize(it.label) == normalize(text) }
            is Match.Missing -> false
        }
        if (exact || Uuid.parseOrNull(text.trim()) != null) return PayeeChoice.Known(match.whole({ it.name }, { it.id.value }).id)
        if (match !is Match.Missing && !args.flag("new_payee")) {
            match.whole({ it.name }, { it.id.value }, " Если это другой, новый получатель — с new_payee=true.")
        }
        return PayeeChoice.New(cleanText(text).trim().ifEmpty { throw ToolError("Имя получателя пустое") })
    }
}

/** Запись — только по полному имени или id: по части имени «Дом» стал бы «Домашними животными». */
private fun <T> Match<T>.whole(name: (T) -> String, id: (T) -> Uuid, hint: String = ""): T {
    val similar = when (this) {
        is Match.Missing -> return orFail()
        is Match.Found -> if (exact) return item else listOf(name(item) to id(item).toString())
        is Match.Ambiguous -> items.map { it.label to it.id }
    }
    val options = similar.take(MAX_SIMILAR).joinToString { (label, key) -> "«${cleanText(label)}» ($key)" }
    throw ToolError("«${cleanText(query)}» подходит не целиком или не к одной записи: $options. Если ясно, что имел в виду человек, повтори с id.$hint")
}

private fun OperationDetails.account(): AccountId = when (this) {
    is OperationDetails.Expense -> accountId
    is OperationDetails.Income -> accountId
    is OperationDetails.Transfer -> fromAccountId
    is OperationDetails.Debt -> accountId
}

private fun OperationDetails.amountMinor(): Long = when (this) {
    is OperationDetails.Expense -> amountMinor
    is OperationDetails.Income -> amountMinor
    is OperationDetails.Transfer -> fromAmountMinor
    is OperationDetails.Debt -> amountMinor
}

private fun OperationDetails.category(): CategoryId? = when (this) {
    is OperationDetails.Expense -> categoryId
    is OperationDetails.Income -> categoryId
    is OperationDetails.Transfer -> categoryId
    is OperationDetails.Debt -> categoryId
}

private fun OperationDetails.payee(): PayeeId? = when (this) {
    is OperationDetails.Expense -> payeeId
    is OperationDetails.Income -> payeeId
    is OperationDetails.Transfer -> null
    is OperationDetails.Debt -> counterpartyId
}

/** Расписание из параметров поверх [old]. Число месяца и день недели, взятые от старта, идут за новым стартом. */
internal fun schedule(args: Args, old: RecurrenceRule?): RecurrenceRule {
    val unit = PeriodUnit.valueOf((args.choice("unit") ?: old?.unit?.name ?: args.requireChoice("unit")).uppercase())
    val same = old?.takeIf { it.unit == unit }
    val step = args.integer("step") ?: same?.step ?: 1
    if (step !in 1..MAX_STEP) throw ToolError("step — от 1 до $MAX_STEP")
    val start = args.date("start_date") ?: old?.startDate ?: args.requireDate("start_date")
    if (start < EARLIEST) throw ToolError("start_date — не раньше $EARLIEST")
    val moved = old != null && start != old.startDate

    val weekdays = if (args.has("weekdays")) {
        args.list("weekdays").orEmpty().map(::weekday).toSet()
    } else {
        same?.weekdays?.takeUnless { moved && it == setOf(same.startDate.dayOfWeek) }.orEmpty()
    }
    if (weekdays.isNotEmpty() && unit != PeriodUnit.WEEK) throw ToolError("weekdays — только для unit=week")
    val monthDay = if (args.has("month_day")) args.integer("month_day") else same?.monthDay?.takeUnless { moved && it == same.startDate.day }
    if (monthDay != null && unit != PeriodUnit.MONTH) throw ToolError("month_day — только для unit=month")
    if (monthDay != null && monthDay !in 1..31) throw ToolError("month_day — от 1 до 31; 31 — последний день месяца")

    val newEnd = args.date("end_date")
    val newCount = args.integer("count")
    if (newEnd != null && newCount != null) throw ToolError("Окончание — либо end_date, либо count")
    if (newCount == 1) throw ToolError("Один раз — это не регулярный платёж: запиши операцию с будущей датой")
    if (newCount != null && newCount !in 2..MAX_COUNT) throw ToolError("count — от 2 до $MAX_COUNT")
    val end = newEnd ?: old?.endDate?.takeIf { !args.has("end_date") && newCount == null }
    val count = newCount ?: old?.count?.takeIf { !args.has("count") && !args.has("end_date") }
    if (end != null && end < start) throw ToolError("Окончание $end раньше начала $start")

    val rule = RecurrenceRule(start, end, unit, step, weekdays, monthDay, count)
    if (rule.firstDates(start, 1).isEmpty()) throw ToolError("По такому расписанию нет ни одной даты")
    return rule
}

private fun weekday(text: String): DayOfWeek =
    WEEKDAYS[text.trim().lowercase()] ?: throw ToolError("weekdays — список из: ${WEEKDAYS.keys.joinToString()}")
