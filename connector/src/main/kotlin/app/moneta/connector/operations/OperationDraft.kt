package app.moneta.connector.operations

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.connector.tool.parseAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.PrefillResult
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import java.util.Currency
import java.util.Locale

private const val MAX_COMMENT = 1_000
private val EARLIEST_DATE = LocalDate(2000, 1, 1)
private val LATEST_AFTER_TODAY = DatePeriod(years = 10)

/** Старше этого курса `AmountPrefill` пошёл бы в сеть: у него та же граница. */
private val STALE_AFTER = DatePeriod(days = 10)

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val CURRENCY_FORMAT = Regex("[A-Z]{3}")

/** Проверенная операция без получателя и меток: они могут быть новыми и заводятся последними. */
internal class OperationDraft(
    val kind: OperationKind,
    val date: LocalDate,
    val account: Account,
    val amount: Money,
    val toAccount: Account?,
    val toAmount: Money?,
    val category: Category?,
    val debtDirection: DebtDirection?,
    val original: Money?,
    val source: ConversionSource?,
    /** Сумма посчитана по курсу в этом вызове. */
    val estimated: Boolean,
    val comment: String?,
)

internal fun OperationDraft.toInput(payeeId: PayeeId?, tagIds: Set<TagId>): OperationInput {
    val details = when (kind) {
        OperationKind.EXPENSE -> OperationDetails.Expense(account.id, amount.amountMinor, category?.id, payeeId, original, source)
        OperationKind.INCOME -> OperationDetails.Income(account.id, amount.amountMinor, category?.id, payeeId, original, source)
        OperationKind.TRANSFER ->
            OperationDetails.Transfer(account.id, amount.amountMinor, toAccount!!.id, toAmount!!.amountMinor, category?.id)
        OperationKind.DEBT -> OperationDetails.Debt(account.id, amount.amountMinor, debtDirection!!, payeeId!!, category?.id)
    }
    return OperationInput(date, details, comment, tagIds)
}

/** Какие категории принимает операция — как на экране ввода. */
internal enum class CategoryMode(val purpose: String) {
    EXPENSE("расхода"),
    INCOME("дохода"),
    TRANSFER_OUT("перевода из бюджета"),
    DEBT_GIVEN("выданного долга"),
    NONE(""),
}

internal fun categoryMode(kind: OperationKind, direction: DebtDirection?, from: Account, to: Account?): CategoryMode = when (kind) {
    OperationKind.EXPENSE -> CategoryMode.EXPENSE
    OperationKind.INCOME -> CategoryMode.INCOME
    OperationKind.TRANSFER -> if (from.inBudget && to?.inBudget == false) CategoryMode.TRANSFER_OUT else CategoryMode.NONE
    OperationKind.DEBT -> if (direction == DebtDirection.GIVEN && from.inBudget) CategoryMode.DEBT_GIVEN else CategoryMode.NONE
}

private fun noCategoryReason(kind: OperationKind, direction: DebtDirection?, from: Account, to: Account?): String = when {
    kind == OperationKind.DEBT && direction == DebtDirection.RECEIVED -> "полученный долг"
    kind == OperationKind.DEBT -> "долг на счёте вне бюджета"
    from.inBudget -> "перевод между счетами бюджета"
    to?.inBudget == true -> "перевод в бюджет"
    else -> "перевод между счетами вне бюджета"
}

private val UNFIT = mapOf(
    OperationKind.EXPENSE to listOf("to_account", "to_amount", "debt_direction"),
    OperationKind.INCOME to listOf("to_account", "to_amount", "debt_direction"),
    OperationKind.TRANSFER to listOf("payee", "debt_direction", "original_amount", "original_currency"),
    OperationKind.DEBT to listOf("to_account", "to_amount", "original_amount", "original_currency", "goal"),
)

/** Пустой неподходящий параметр — не ошибка: модель присылает `null` и вместо «не задан». */
private fun checkFits(args: Args, kind: OperationKind) {
    UNFIT.getValue(kind).firstOrNull { args.text(it) != null }?.let {
        throw ToolError("Параметр «$it» не подходит для вида ${kind.label}")
    }
}

internal val OperationKind.label: String get() = name.lowercase()

private fun ToolContext.checkedDate(date: LocalDate): LocalDate {
    val latest = today().plus(LATEST_AFTER_TODAY)
    if (date < EARLIEST_DATE || date > latest) {
        throw ToolError("Дата $date похожа на опечатку: допустимы даты с $EARLIEST_DATE по $latest")
    }
    return date
}

/** [current] — счета правимой операции: им разрешено быть в архиве. */
private suspend fun ToolContext.accountOf(args: Args, name: String, current: Collection<AccountId> = emptyList()): Account {
    val account = exactAccount(args.requireText(name))
    if (account.archived && account.id !in current) {
        throw ToolError("Счёт «${cleanText(account.name)}» в архиве: новую операцию на него не записать")
    }
    return account
}

private suspend fun ToolContext.categoryOf(args: Args, mode: CategoryMode, noneReason: String, current: Category?): Category? {
    val text = args.text("category") ?: return null
    if (mode == CategoryMode.NONE) throw ToolError("Для такой операции категория не нужна: $noneReason. Убери category")
    val category = exactCategory(text)
    val name = cleanText(category.name)
    if (category.archived && category.id != current?.id) throw ToolError("Категория «$name» в архиве")
    // Категория расхода у дохода — возврат в её конверт.
    if (category.kind == CategoryKind.INCOME && mode != CategoryMode.INCOME) {
        throw ToolError(
            "Категория «$name» — для доходов, для ${mode.purpose} не подходит. " +
                "Выбери другую из list_categories или не передавай category",
        )
    }
    return category
}

private fun currencyOf(text: String): CurrencyCode {
    val code = text.trim().uppercase(Locale.ROOT)
    val known = CURRENCY_FORMAT.matches(code) && runCatching { Currency.getInstance(code) }.isSuccess
    if (!known) throw ToolError("Неизвестная валюта «${cleanText(text)}»: нужен код из трёх букв, например USD")
    return CurrencyCode(code)
}

/** [kept] — прежняя сумма зачисления правимого перевода. */
private fun toAmountOf(args: Args, account: Account, amount: Money, toAccount: Account, kept: Money?): Money {
    if (toAccount.id == account.id) throw ToolError("Счета перевода должны отличаться")
    val from = account.currency
    val to = toAccount.currency
    val given = args.amount("to_amount", to)
    if (from == to) {
        if (given != null && given != amount) {
            throw ToolError(
                "Счета в одной валюте: зачисление равно списанию, to_amount не нужен. Комиссию запиши отдельным расходом",
            )
        }
        return amount
    }
    return given ?: kept?.takeIf { it.currency == to } ?: throw if (kept != null) {
        currencyChanged(kept.currency, to, "to_amount")
    } else {
        ToolError(
            "Счета в разных валютах (${from.value} → ${to.value}): передай to_amount — сколько пришло в ${to.value}. " +
                "Не знаешь — спроси пользователя, по курсу не считай",
        )
    }
}

private class Purchase(val amount: Money, val original: Money?, val source: ConversionSource?, val estimated: Boolean = false)

/** Сумма в валюте счёта по сохранённому курсу: тем же кодом, что подставляет экран ввода, но без сети. */
private suspend fun ToolContext.estimate(original: Money, account: Account, date: LocalDate, kind: OperationKind): Purchase {
    val target = account.currency
    if (date > today()) {
        throw ToolError("Для будущей операции нужна amount в валюте счёта: исходная валюта у запланированной не хранится")
    }
    fun noRate(currency: CurrencyCode): Nothing = throw ToolError(
        "Нет свежего курса ${currency.value} на $date: передай amount — сколько списалось со счёта в ${target.value}",
    )

    val rates = get<ExchangeRateRepository>()
    for (currency in setOfNotNull(original.currency, target, USD.takeIf { account.rateBank != null }) - AMD) {
        val rate = rates.observeRateOnOrBefore(currency, AMD, date).first()
        if (rate == null || rate.date < date.minus(STALE_AFTER)) noRate(currency)
    }
    val direction = if (kind == OperationKind.INCOME) PrefillDirection.INCOME else PrefillDirection.EXPENSE
    val result = try {
        get<AmountPrefill>().prefill(account.id, original, date, direction)
    } catch (_: ArithmeticException) {
        throw ToolError("Сумма слишком большая")
    }
    return when (result) {
        is PrefillResult.MissingRate -> noRate(result.currency)
        is PrefillResult.Ready -> {
            val amount = result.prefill.amount
            if (amount.amountMinor <= 0) throw ToolError("Сумма покупки слишком мала для пересчёта: передай amount в ${target.value}")
            Purchase(amount, original, result.prefill.source, estimated = true)
        }
    }
}

private fun checkPurchaseCurrency(currency: CurrencyCode, account: Account) {
    if (currency == account.currency) throw ToolError("Валюта покупки совпадает с валютой счёта: передай только amount")
}

private fun onlyTogether() = ToolError("original_amount и original_currency передают только вместе")

private suspend fun ToolContext.newPurchase(args: Args, account: Account, date: LocalDate, kind: OperationKind): Purchase {
    val currency = args.text("original_currency")?.let(::currencyOf)
    if ((currency == null) != (args.text("original_amount") == null)) throw onlyTogether()
    if (currency == null) return Purchase(args.requireAmount("amount", account.currency), null, null)
    checkPurchaseCurrency(currency, account)
    val original = args.requireAmount("original_amount", currency)
    val amount = args.amount("amount", account.currency)
    return if (amount != null) Purchase(amount, original, ConversionSource.MANUAL) else estimate(original, account, date, kind)
}

internal suspend fun ToolContext.newDraft(args: Args): OperationDraft {
    val kind = OperationKind.valueOf(args.requireChoice("kind").uppercase())
    checkFits(args, kind)
    val date = args.date("date")?.let { checkedDate(it) } ?: today()
    val account = accountOf(args, "account")
    val purchase = when (kind) {
        OperationKind.EXPENSE, OperationKind.INCOME -> newPurchase(args, account, date, kind)
        OperationKind.TRANSFER, OperationKind.DEBT -> Purchase(args.requireAmount("amount", account.currency), null, null)
    }
    val toAccount = if (kind == OperationKind.TRANSFER) accountOf(args, "to_account") else null
    val toAmount = toAccount?.let { toAmountOf(args, account, purchase.amount, it, kept = null) }
    val direction = if (kind == OperationKind.DEBT) DebtDirection.valueOf(args.requireChoice("debt_direction").uppercase()) else null
    val category = categoryOf(
        args, categoryMode(kind, direction, account, toAccount), noCategoryReason(kind, direction, account, toAccount), current = null,
    )
    return OperationDraft(
        kind, date, account, purchase.amount, toAccount, toAmount, category, direction,
        purchase.original, purchase.source, purchase.estimated, checkedText("comment", args.text("comment"), MAX_COMMENT),
    )
}

private val NOT_CLEARABLE = listOf("kind", "date", "account", "amount", "to_account", "to_amount", "debt_direction")

internal fun OperationDetails.amountMinor(): Long = when (this) {
    is OperationDetails.Expense -> amountMinor
    is OperationDetails.Income -> amountMinor
    is OperationDetails.Transfer -> fromAmountMinor
    is OperationDetails.Debt -> amountMinor
}

/** Черновик из сохранённой операции [current], на которую наложены переданные параметры. */
internal suspend fun ToolContext.editedDraft(args: Args, current: OperationInput): OperationDraft {
    NOT_CLEARABLE.firstOrNull { args.has(it) && args.text(it) == null }?.let { throw ToolError("Поле «$it» нельзя очистить") }
    val was = current.details
    val kind = args.choice("kind")?.let { OperationKind.valueOf(it.uppercase()) } ?: was.kind
    if (kind != was.kind && OperationKind.DEBT in listOf(kind, was.kind)) {
        throw ToolError("Долг нельзя превратить в другую операцию и наоборот: удали её и создай новую")
    }
    checkFits(args, kind)
    val date = args.date("date")?.let { checkedDate(it) } ?: current.date

    val known = accounts.observeAccounts().first().associateBy { it.id }
    fun knownAccount(id: AccountId) = known[id] ?: throw ToolError("Счёт этой операции удалён, изменить её нельзя")
    val wasAccount = knownAccount(was.primaryAccountId())
    val wasTransfer = was as? OperationDetails.Transfer
    val wasTo = wasTransfer?.let { knownAccount(it.toAccountId) }
    val account = if (args.has("account")) accountOf(args, "account", was.accountIds()) else wasAccount
    val toAccount = when {
        kind != OperationKind.TRANSFER -> null
        args.has("to_account") || wasTo == null -> accountOf(args, "to_account", was.accountIds())
        else -> wasTo
    }

    val wasAmount = Money(was.amountMinor(), wasAccount.currency)
    val purchase = if (kind == OperationKind.EXPENSE || kind == OperationKind.INCOME) {
        editedPurchase(args, was, wasAmount, account, date, kind)
    } else {
        Purchase(editedAmount(args, wasAmount, account), null, null)
    }
    val wasToAmount = if (wasTransfer != null && wasTo != null) Money(wasTransfer.toAmountMinor, wasTo.currency) else null
    val toAmount = toAccount?.let { toAmountOf(args, account, purchase.amount, it, wasToAmount) }
    if (wasToAmount != null && toAmount == wasToAmount && toAmount.currency != account.currency &&
        purchase.amount != wasAmount && !args.has("to_amount")
    ) {
        throw ToolError("Счета в разных валютах: передай и to_amount (сейчас ${money(toAmount)}). Не изменилось — передай прежнее")
    }

    val wasDirection = (was as? OperationDetails.Debt)?.direction
    val direction = args.choice("debt_direction")?.let { DebtDirection.valueOf(it.uppercase()) } ?: wasDirection
    val mode = categoryMode(kind, direction, account, toAccount)
    val wasCategory = was.categoryId()?.let { id -> categories.observeCategories().first().firstOrNull { it.id == id } }
    val category = when {
        args.has("category") -> categoryOf(args, mode, noCategoryReason(kind, direction, account, toAccount), wasCategory)
        kind == was.kind && mode == categoryMode(was.kind, wasDirection, wasAccount, wasTo) -> wasCategory
        else -> null
    }
    val comment = if (args.has("comment")) checkedText("comment", args.text("comment"), MAX_COMMENT) else current.comment
    return OperationDraft(
        kind, date, account, purchase.amount, toAccount, toAmount, category, direction,
        purchase.original, purchase.source, purchase.estimated, comment,
    )
}

private fun currencyChanged(from: CurrencyCode, to: CurrencyCode, parameter: String) =
    ToolError("Валюта счёта меняется с ${from.value} на ${to.value}: передай $parameter в ${to.value}")

/** Прежнее число в другой валюте — другие деньги: сумму надо назвать заново. */
private fun editedAmount(args: Args, was: Money, account: Account): Money = args.amount("amount", account.currency)
    ?: was.takeIf { it.currency == account.currency }
    ?: throw currencyChanged(was.currency, account.currency, "amount")

private suspend fun ToolContext.editedPurchase(
    args: Args,
    was: OperationDetails,
    wasAmount: Money,
    account: Account,
    date: LocalDate,
    kind: OperationKind,
): Purchase {
    val (wasOriginal, wasSource) = when (was) {
        is OperationDetails.Expense -> was.original to was.conversionSource
        is OperationDetails.Income -> was.original to was.conversionSource
        else -> null to null
    }
    val amountText = args.text("original_amount")
    val currencyText = args.text("original_currency")
    if (args.has("original_amount") && amountText == null) {
        if (currencyText != null) throw onlyTogether()
        return Purchase(editedAmount(args, wasAmount, account), null, null)
    }
    if (args.has("original_currency") && currencyText == null) {
        throw ToolError("Поле «original_currency» отдельно не очистить: передай пустой original_amount")
    }
    val original = if (amountText != null || currencyText != null) {
        val currency = currencyText?.let(::currencyOf) ?: wasOriginal?.currency ?: throw onlyTogether()
        checkPurchaseCurrency(currency, account)
        args.amount("original_amount", currency) ?: sameNumber(wasOriginal ?: throw onlyTogether(), currency)
    } else {
        wasOriginal?.takeIf { it.currency != account.currency }
    }
    if (original != null && original != wasOriginal && !args.has("amount")) return estimate(original, account, date, kind)
    val amount = editedAmount(args, wasAmount, account)
    val source = when {
        original == null -> null
        original == wasOriginal && amount == wasAmount -> wasSource
        else -> ConversionSource.MANUAL
    }
    return Purchase(amount, original, source)
}

/** «20 USD» → «20 EUR»; лишние для новой валюты знаки — ошибка, а не округление. */
private fun sameNumber(money: Money, currency: CurrencyCode): Money {
    val text = money.toDecimalString()
    return parseAmount(if ('.' in text) text.trimEnd('0').trimEnd('.') else text, currency)
}
