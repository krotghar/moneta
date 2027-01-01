package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.content.secondSum
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.tagColorOf
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.Conversion
import app.moneta.feature.operations.entry.logic.TransferRate
import kotlinx.datetime.LocalDate

/** [total] — the spending of the day for the right of its header («−12 400 ֏»), `null` without spending. */
internal data class FeedDay(val date: LocalDate, val header: String, val rows: List<FeedRow>, val total: String? = null)

/** An operation dated after today: a row of the planned part of the feed; it opens the operation. */
internal data class PlannedOperation(
    val id: String,
    val date: LocalDate,
    val title: String,
    val subtitle: String,
    val icon: String,
    val badge: String,
    val amount: Money,
    val amountKind: AmountKind,
    val operationId: OperationId,
) {
    fun content() = PlannedRowUiContent(title, subtitle, icon, badge, late = false, amount, amountKind)
}

internal data class FeedRow(
    val operationId: OperationId,
    val title: String,
    val subtitle: String,
    val mark: OperationMark?,
    val avatar: OperationAvatar,
    val amount: Money,
    /** The amount in the currency of the account: what the balances count; [amount] is the original one of a foreign purchase. */
    val accountAmount: Money,
    val amountKind: AmountKind,
    val secondary: Money?,
    val secondaryPrefix: String,
    val tags: List<TagLabel>,
    val reconciled: Boolean = false,
    /** «конверт −3 200 ֏»: this is the latest expense of an envelope that went below zero in its month. */
    val alert: String? = null,
    val isDebt: Boolean = false,
    val isUncategorized: Boolean = false,
) {
    fun content(todo: String?) = OperationRowUi(
        title = title,
        subtitle = subtitle,
        avatar = avatar,
        amount = amount,
        amountKind = amountKind,
        mark = mark,
        second = secondary?.let { secondSum(it, exact = secondaryPrefix == "→") },
        tags = tags,
        reconciled = reconciled,
        alert = alert,
        todo = todo,
    )
}

/** Conversion by the rate of the operation date; `null` as a whole means that rates are not available. */
internal typealias FeedRates = (Money, CurrencyCode, LocalDate) -> Conversion

internal object FeedMapper {

    private const val NO_CATEGORY = Words.NO_CATEGORY
    private const val UNKNOWN = "—"
    private val UNKNOWN_CURRENCY = CurrencyCode("XXX")
    private const val SEPARATOR = " · "

    fun map(
        operations: List<Operation>,
        accounts: List<Account>,
        categories: List<Category>,
        payees: List<Payee>,
        tags: List<Tag>,
        mainCurrency: CurrencyCode?,
        rates: FeedRates?,
        today: LocalDate,
        oneTimeRules: Set<RecurringOperationId>,
        alerts: Map<OperationId, Money> = emptyMap(),
    ): List<FeedDay> {
        val context = Context.of(accounts, categories, payees, tags, mainCurrency, rates, oneTimeRules)
        val sums = FeedSums(mainCurrency, rates)
        return operations
            .groupBy { it.date }
            .map { (date, dayOperations) ->
                FeedDay(
                    date = date,
                    header = RuDates.dayHeader(date, today),
                    rows = dayOperations.map { operation ->
                        val row = row(operation, context)
                        alerts[operation.id]?.let { row.copy(alert = "конверт ${formatAmount(it, AmountSign.Auto)}") } ?: row
                    },
                    total = sums.dayTotal(dayOperations, context.accounts),
                )
            }
    }

    /** A refund or a posted repeating payment; [oneTimeRules] are not repeating. */
    fun markOf(operation: Operation, categories: Map<CategoryId, Category>, oneTimeRules: Set<RecurringOperationId>): OperationMark? {
        val details = operation.details
        val refund = details is OperationDetails.Income && details.categoryId?.let(categories::get)?.kind == CategoryKind.EXPENSE
        return when {
            refund -> OperationMark.Refund
            operation.recurringOperationId.let { it != null && it !in oneTimeRules } -> OperationMark.Recurring
            else -> null
        }
    }

    /** Operations dated after [today], nearest first, as planned rows of the feed. */
    fun planned(
        operations: List<Operation>,
        accounts: List<Account>,
        categories: List<Category>,
        payees: List<Payee>,
        tags: List<Tag>,
        today: LocalDate,
        oneTimeRules: Set<RecurringOperationId>,
    ): List<PlannedOperation> {
        val context = Context.of(accounts, categories, payees, tags, mainCurrency = null, rates = null, oneTimeRules)
        return operations.sortedBy { it.date }.map { operation ->
            val row = row(operation, context)
            PlannedOperation(
                id = operation.id.value.toString(),
                date = operation.date,
                title = row.title,
                subtitle = row.subtitle,
                icon = row.avatar.iconName,
                badge = RuDates.shortDate(operation.date, today),
                amount = row.accountAmount,
                amountKind = row.amountKind,
                operationId = operation.id,
            )
        }
    }

    private class Context(
        val accounts: Map<AccountId, Account>,
        val categories: Map<CategoryId, Category>,
        val payees: Map<PayeeId, Payee>,
        val tags: Map<TagId, Tag>,
        val mainCurrency: CurrencyCode?,
        val rates: FeedRates?,
        /** Posted from these, an operation is an ordinary one: a one-time rule (7.6) is not a repeating payment. */
        val oneTimeRules: Set<RecurringOperationId>,
    ) {
        companion object {
            fun of(
                accounts: List<Account>,
                categories: List<Category>,
                payees: List<Payee>,
                tags: List<Tag>,
                mainCurrency: CurrencyCode?,
                rates: FeedRates?,
                oneTimeRules: Set<RecurringOperationId>,
            ) = Context(
                accounts = accounts.associateBy { it.id },
                categories = categories.associateBy { it.id },
                payees = payees.associateBy { it.id },
                tags = tags.associateBy { it.id },
                mainCurrency = mainCurrency,
                rates = rates,
                oneTimeRules = oneTimeRules,
            )
        }

        fun accountName(id: AccountId): String = accounts[id]?.name ?: UNKNOWN

        fun converted(money: Money, date: LocalDate): Money? {
            val main = mainCurrency ?: return null
            val convert = rates ?: return null
            if (money.currency == main) return null
            return (convert(money, main, date) as? Conversion.Converted)?.result
        }
    }

    private fun row(operation: Operation, context: Context): FeedRow {
        val tagLabels = operation.tagIds
            .mapNotNull { context.tags[it] }
            .sortedBy { it.name }
            .map { TagLabel(it.name, tagColorOf(it.id)) }
        val mark = markOf(operation, context.categories, context.oneTimeRules)
        val comment = operation.comment
        return when (val details = operation.details) {
            is OperationDetails.Expense -> {
                val account = context.accounts[details.accountId]
                val money = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY)
                val category = details.categoryId?.let(context.categories::get)
                FeedRow(
                    operationId = operation.id,
                    title = category?.name ?: NO_CATEGORY,
                    subtitle = subtitle(
                        details.payeeId?.let { context.payees[it]?.name },
                        context.accountName(details.accountId),
                        comment,
                    ),
                    mark = mark,
                    avatar = avatar(category, context.categories),
                    amount = details.original ?: money,
                    accountAmount = money,
                    amountKind = AmountKind.Expense,
                    secondary = if (details.original != null) money else context.converted(money, operation.date),
                    secondaryPrefix = if (details.original != null) "→" else "≈",
                    tags = tagLabels,
                    reconciled = operation.reconciled,
                    isUncategorized = category == null,
                )
            }

            is OperationDetails.Income -> {
                val account = context.accounts[details.accountId]
                val money = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY)
                val category = details.categoryId?.let(context.categories::get)
                FeedRow(
                    operationId = operation.id,
                    title = category?.name ?: NO_CATEGORY,
                    subtitle = subtitle(
                        details.payeeId?.let { context.payees[it]?.name },
                        context.accountName(details.accountId),
                        comment,
                    ),
                    mark = mark,
                    avatar = avatar(category, context.categories),
                    amount = details.original ?: money,
                    accountAmount = money,
                    amountKind = AmountKind.Income,
                    secondary = if (details.original != null) money else context.converted(money, operation.date),
                    secondaryPrefix = if (details.original != null) "→" else "≈",
                    tags = tagLabels,
                    reconciled = operation.reconciled,
                )
            }

            is OperationDetails.Transfer -> {
                val from = context.accounts[details.fromAccountId]
                val to = context.accounts[details.toAccountId]
                val fromMoney = Money(details.fromAmountMinor, from?.currency ?: UNKNOWN_CURRENCY)
                val toMoney = Money(details.toAmountMinor, to?.currency ?: UNKNOWN_CURRENCY)
                val crossCurrency = fromMoney.currency != toMoney.currency
                val category = details.categoryId?.let(context.categories::get)
                FeedRow(
                    operationId = operation.id,
                    title = "${context.accountName(details.fromAccountId)} → ${context.accountName(details.toAccountId)}",
                    subtitle = subtitle(
                        if (crossCurrency) TransferRate.number(fromMoney, toMoney)?.let { "курс $it" } else null,
                        category?.name,
                        comment,
                    ).ifEmpty { Words.TRANSFER },
                    mark = mark,
                    avatar = OperationAvatar.Transfer,
                    amount = fromMoney,
                    accountAmount = fromMoney,
                    amountKind = AmountKind.Transfer,
                    secondary = toMoney.takeIf { crossCurrency },
                    secondaryPrefix = "→",
                    tags = tagLabels,
                    reconciled = operation.reconciled,
                )
            }

            is OperationDetails.Debt -> {
                val account = context.accounts[details.accountId]
                val counterparty = context.payees[details.counterpartyId]?.name
                FeedRow(
                    operationId = operation.id,
                    title = if (counterparty != null) "Долг · $counterparty" else "Долг",
                    subtitle = subtitle(
                        context.accountName(details.accountId),
                        comment,
                    ),
                    mark = mark,
                    avatar = OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite),
                    amount = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY),
                    accountAmount = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY),
                    amountKind = if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income,
                    secondary = null,
                    secondaryPrefix = "≈",
                    tags = tagLabels,
                    reconciled = operation.reconciled,
                    isDebt = true,
                )
            }
        }
    }

    private fun avatar(category: Category?, byId: Map<CategoryId, Category>): OperationAvatar.Category =
        if (category == null) {
            OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
        } else {
            categoryVisualOf(category, byId).let { OperationAvatar.Category(it.icon, it.color) }
        }

    private fun subtitle(vararg parts: String?): String =
        parts.filter { !it.isNullOrBlank() }.joinToString(SEPARATOR)
}
