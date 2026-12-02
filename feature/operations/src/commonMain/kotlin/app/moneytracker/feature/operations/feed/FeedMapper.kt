package app.moneytracker.feature.operations.feed

import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.OperationAvatar
import app.moneytracker.core.designsystem.component.TagLabel
import app.moneytracker.core.designsystem.component.iconName
import app.moneytracker.core.designsystem.format.RuDates
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.designsystem.mapping.categoryPath
import app.moneytracker.core.designsystem.mapping.iconOrFallback
import app.moneytracker.core.designsystem.mapping.tagColorOf
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.rates.Conversion
import app.moneytracker.feature.operations.entry.logic.TransferRate
import kotlinx.datetime.LocalDate

internal data class FeedDay(val header: String, val rows: List<FeedRow>)

internal data class FeedRow(
    val operationId: OperationId,
    val title: String,
    val subtitle: String,
    val subtitleIcon: String?,
    val avatar: OperationAvatar,
    val amount: Money,
    /** The amount in the currency of the account: what the balances count; [amount] is the original one of a foreign purchase. */
    val accountAmount: Money,
    val amountKind: AmountKind,
    val secondary: Money?,
    val secondaryPrefix: String,
    val tags: List<TagLabel>,
)

/** Conversion by the rate of the operation date; `null` as a whole means that rates are not available. */
internal typealias FeedRates = (Money, CurrencyCode, LocalDate) -> Conversion

internal object FeedMapper {

    private const val NO_CATEGORY = "Без категории"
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
    ): List<FeedDay> {
        val context = Context.of(accounts, categories, payees, tags, mainCurrency, rates)
        return operations
            .groupBy { it.date }
            .map { (date, dayOperations) ->
                FeedDay(RuDates.dayHeader(date, today), dayOperations.map { row(it, context) })
            }
    }

    /** Operations dated after [today], nearest first, as rows of the «Запланировано» block. */
    fun planned(
        operations: List<Operation>,
        accounts: List<Account>,
        categories: List<Category>,
        payees: List<Payee>,
        tags: List<Tag>,
        today: LocalDate,
    ): List<PlannedOperation> {
        val context = Context.of(accounts, categories, payees, tags, mainCurrency = null, rates = null)
        return operations.sortedBy { it.date }.map { operation ->
            val row = row(operation, context)
            PlannedOperation(
                id = operation.id.value.toString(),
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
    ) {
        companion object {
            fun of(
                accounts: List<Account>,
                categories: List<Category>,
                payees: List<Payee>,
                tags: List<Tag>,
                mainCurrency: CurrencyCode?,
                rates: FeedRates?,
            ) = Context(
                accounts = accounts.associateBy { it.id },
                categories = categories.associateBy { it.id },
                payees = payees.associateBy { it.id },
                tags = tags.associateBy { it.id },
                mainCurrency = mainCurrency,
                rates = rates,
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
        val recurring = operation.recurringOperationId != null
        val comment = operation.comment
        return when (val details = operation.details) {
            is OperationDetails.Expense -> {
                val account = context.accounts[details.accountId]
                val money = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY)
                val category = details.categoryId?.let(context.categories::get)
                FeedRow(
                    operationId = operation.id,
                    title = category?.let { categoryPath(it, context.categories) } ?: NO_CATEGORY,
                    subtitle = subtitle(
                        recurring.takeIf { it }?.let { "регулярная" },
                        details.payeeId?.let { context.payees[it]?.name },
                        context.accountName(details.accountId),
                        comment,
                    ),
                    subtitleIcon = MtIcons.PLANNED.takeIf { recurring },
                    avatar = avatar(category),
                    amount = details.original ?: money,
                    accountAmount = money,
                    amountKind = AmountKind.Expense,
                    secondary = if (details.original != null) money else context.converted(money, operation.date),
                    secondaryPrefix = if (details.original != null) "→" else "≈",
                    tags = tagLabels,
                )
            }

            is OperationDetails.Income -> {
                val account = context.accounts[details.accountId]
                val money = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY)
                val category = details.categoryId?.let(context.categories::get)
                val refund = category?.kind == CategoryKind.EXPENSE
                val path = category?.let { categoryPath(it, context.categories) } ?: NO_CATEGORY
                FeedRow(
                    operationId = operation.id,
                    title = if (refund) "$path · возврат" else path,
                    subtitle = subtitle(
                        recurring.takeIf { it }?.let { "регулярная" },
                        details.payeeId?.let { context.payees[it]?.name },
                        context.accountName(details.accountId),
                        comment,
                        category?.takeIf { refund }?.let { "в конверт «${it.name}»" },
                    ),
                    subtitleIcon = when {
                        refund -> MtIcons.REFUND
                        recurring -> MtIcons.PLANNED
                        else -> null
                    },
                    avatar = avatar(category),
                    amount = details.original ?: money,
                    accountAmount = money,
                    amountKind = AmountKind.Income,
                    secondary = if (details.original != null) money else context.converted(money, operation.date),
                    secondaryPrefix = if (details.original != null) "→" else "≈",
                    tags = tagLabels,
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
                        recurring.takeIf { it }?.let { "регулярная" },
                        if (crossCurrency) TransferRate.number(fromMoney, toMoney)?.let { "курс $it" } else null,
                        category?.let { categoryPath(it, context.categories) },
                        comment,
                    ),
                    subtitleIcon = MtIcons.PLANNED.takeIf { recurring },
                    avatar = OperationAvatar.Transfer,
                    amount = fromMoney,
                    accountAmount = fromMoney,
                    amountKind = AmountKind.Transfer,
                    secondary = toMoney.takeIf { crossCurrency },
                    secondaryPrefix = "→",
                    tags = tagLabels,
                )
            }

            is OperationDetails.Debt -> {
                val account = context.accounts[details.accountId]
                val counterparty = context.payees[details.counterpartyId]?.name
                FeedRow(
                    operationId = operation.id,
                    title = if (counterparty != null) "Долг · $counterparty" else "Долг",
                    subtitle = subtitle(
                        recurring.takeIf { it }?.let { "регулярная" },
                        context.accountName(details.accountId),
                        comment,
                    ),
                    subtitleIcon = MtIcons.PLANNED.takeIf { recurring },
                    avatar = OperationAvatar.Category("handshake", CategoryColor.Graphite),
                    amount = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY),
                    accountAmount = Money(details.amountMinor, account?.currency ?: UNKNOWN_CURRENCY),
                    amountKind = if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income,
                    secondary = null,
                    secondaryPrefix = "≈",
                    tags = tagLabels,
                )
            }
        }
    }

    private fun avatar(category: Category?): OperationAvatar.Category =
        if (category == null) {
            OperationAvatar.Category("help", CategoryColor.Graphite)
        } else {
            OperationAvatar.Category(iconOrFallback(category.icon), categoryColorOf(category.color, category.id))
        }

    private fun subtitle(vararg parts: String?): String =
        parts.filter { !it.isNullOrBlank() }.joinToString(SEPARATOR)
}
