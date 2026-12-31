package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.tagColorOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.Conversion
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedMapper
import app.moneta.feature.operations.feed.FeedRates
import app.moneta.feature.operations.feed.FeedSearch
import app.moneta.feature.operations.feed.FeedSums
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.emptyTransferTitle
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

/** What the rows are made of besides the operations. Rows are kept while it is the same instance. */
internal class TableRefs(
    val accounts: List<Account>,
    val categories: List<Category>,
    payees: List<Payee>,
    tags: List<Tag>,
    val mainCurrency: CurrencyCode?,
    val rates: FeedRates?,
    val authors: Map<AuthorId, String>,
    val today: LocalDate,
    val oneTimeRules: Set<RecurringOperationId> = emptySet(),
) {
    val names: FeedSearch.Names = FeedSearch.Names.of(accounts, categories, payees, tags)
    val sums: FeedSums = FeedSums(mainCurrency, rates)
}

/** A line of the table: a saved [operation] or an [occurrence] of a rule that waits. */
internal class TableRow(
    /** `FeedDetail.encode()` of what the card shows. */
    val key: String,
    val operation: Operation?,
    val occurrence: PlannedOccurrence?,
    val date: LocalDate,
    /** The payee cell: never empty, so an edit of it starts from [payee]. */
    val title: String,
    /** The name of the payee of an expense or income, empty without one. */
    val payee: String,
    val category: String,
    val visual: OperationAvatar,
    val accountName: String,
    val comment: String,
    /** In the currency of the account, as the balances and the budget count it. */
    val amount: Money,
    val amountKind: AmountKind,
    /** The amount of a foreign purchase or what a transfer between currencies brings. */
    val secondary: Money?,
    /** [amount] in the main currency; `null` without a rate. */
    val mainMinor: Long?,
    val tags: List<TagLabel>,
    val author: String?,
    /** Waits above the operations: an occurrence or an operation dated after today. */
    val planned: Boolean,
    val overdue: Boolean,
    val uncategorized: Boolean,
    private val today: LocalDate,
    val mark: OperationMark? = null,
) {
    /** «28 янв», of another year «28.01.27»: with a name of the month it would not fit the column. */
    val dateText: String by lazy(LazyThreadSafetyMode.NONE) {
        if (date.year == today.year) RuDates.dayMonthShort(date) else listOf(date.day, date.month.number, date.year % 100).joinToString(".") { it.twoDigits() }
    }

    /** With the day of the week, if there is room for it: of this year only. */
    fun dateText(weekday: Boolean): String =
        if (weekday && date.year == today.year) "$dateText ${RuDates.weekdayShort(date.dayOfWeek)}" else dateText

    val amountText: String by lazy(LazyThreadSafetyMode.NONE) {
        formatAmount(
            amount,
            when (amountKind) {
                AmountKind.Expense -> AmountSign.Minus
                AmountKind.Income -> AmountSign.Plus
                else -> AmountSign.None
            },
        )
    }

    /** Nothing of an occurrence is changed in place. */
    fun access(field: EditField, accounts: Map<AccountId, Account>, today: LocalDate, linkedToGoal: Boolean = false): EditAccess =
        operation?.let { EditRules.access(it, field, accounts, today, linkedToGoal) } ?: EditAccess.None(null)
}

private fun Int.twoDigits(): String = toString().padStart(2, '0')

/** The rows of all operations, in the order of the repository, with what they were made of. */
internal class TableRows(val refs: TableRefs, val rows: List<TableRow>)

/** What stands for no category: a transfer the budget pays from its free money is named after it, like in the form. */
internal fun noCategoryTitle(details: OperationDetails, accounts: Map<AccountId, Account>): String =
    if (details is OperationDetails.Transfer) emptyTransferTitle(accounts[details.toAccountId]) else NO_CATEGORY_TITLE

internal object TableRowMapper {

    /** A row of [previous] is taken again when its operation, its place in [uncategorizedIds] and [refs] are the same. */
    fun map(operations: List<Operation>, refs: TableRefs, uncategorizedIds: Set<OperationId>, previous: TableRows? = null): TableRows {
        val kept = HashMap<OperationId, TableRow>()
        if (previous?.refs === refs) previous.rows.forEach { row -> row.operation?.let { kept[it.id] = row } }
        return TableRows(
            refs,
            operations.map { operation ->
                val uncategorized = operation.id in uncategorizedIds
                kept[operation.id]?.takeIf { it.uncategorized == uncategorized && it.operation == operation }
                    ?: row(operation, refs, uncategorized)
            },
        )
    }

    /** An occurrence whose account is unknown is left out, as in the feed. */
    fun planned(occurrences: List<PlannedOccurrence>, refs: TableRefs): List<TableRow> = occurrences.mapNotNull { occurrence ->
        val details = occurrence.rule.details
        val shape = shape(details, refs)
        if (shape.amount.currency == UNKNOWN_CURRENCY) return@mapNotNull null
        TableRow(
            key = FeedDetail.Planned(occurrence.key).encode(),
            operation = null,
            occurrence = occurrence,
            date = occurrence.date,
            title = shape.title,
            payee = shape.payee,
            category = shape.category,
            visual = shape.visual,
            accountName = shape.accountName,
            comment = occurrence.rule.comment.orEmpty(),
            amount = shape.amount,
            amountKind = shape.kind,
            secondary = shape.secondary,
            mainMinor = mainMinor(shape.amount, occurrence.date, refs),
            tags = emptyList(),
            author = null,
            planned = true,
            overdue = occurrence.isOverdue(refs.today),
            uncategorized = false,
            today = refs.today,
        )
    }

    private fun row(operation: Operation, refs: TableRefs, uncategorized: Boolean): TableRow {
        val shape = shape(operation.details, refs)
        return TableRow(
            key = FeedDetail.Operation(operation.id).encode(),
            operation = operation,
            occurrence = null,
            date = operation.date,
            title = shape.title,
            payee = shape.payee,
            category = shape.category,
            visual = shape.visual,
            accountName = shape.accountName,
            comment = operation.comment.orEmpty(),
            amount = shape.amount,
            amountKind = shape.kind,
            secondary = shape.secondary,
            mainMinor = mainMinor(shape.amount, operation.date, refs),
            tags = tagLabels(operation.tagIds, refs),
            author = refs.authors[operation.meta.authorId],
            planned = operation.date > refs.today,
            overdue = false,
            uncategorized = uncategorized,
            today = refs.today,
            mark = FeedMapper.markOf(operation, refs.names.categories, refs.oneTimeRules),
        )
    }

    private class Shape(
        val title: String,
        val payee: String,
        val category: String,
        val visual: OperationAvatar,
        val accountName: String,
        val amount: Money,
        val kind: AmountKind,
        val secondary: Money?,
    )

    private fun shape(details: OperationDetails, refs: TableRefs): Shape {
        val names = refs.names
        val category = details.categoryId()?.let(names.categories::get)
        val person = details.payeeId()?.let(names.payees::get)?.name
        fun money(id: AccountId, minor: Long) = Money(minor, names.accounts[id]?.currency ?: UNKNOWN_CURRENCY)
        fun accountName(id: AccountId) = names.accounts[id]?.name ?: UNKNOWN
        fun ofPayee(accountId: AccountId, minor: Long, kind: AmountKind, original: Money?) = Shape(
            title = person ?: category?.name ?: "Без получателя",
            payee = person.orEmpty(),
            category = category?.name ?: NO_CATEGORY_TITLE,
            visual = visual(category, refs) ?: OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite),
            accountName = accountName(accountId),
            amount = money(accountId, minor),
            kind = kind,
            secondary = original,
        )
        val noCategory = if (EditRules.categoryMode(details, names.accounts) == CategoryMode.None) null else noCategoryTitle(details, names.accounts)
        return when (details) {
            is OperationDetails.Expense -> ofPayee(details.accountId, details.amountMinor, AmountKind.Expense, details.original)
            is OperationDetails.Income -> ofPayee(details.accountId, details.amountMinor, AmountKind.Income, details.original)
            is OperationDetails.Transfer -> {
                val from = money(details.fromAccountId, details.fromAmountMinor)
                val to = money(details.toAccountId, details.toAmountMinor)
                Shape(
                    title = "${accountName(details.fromAccountId)} → ${accountName(details.toAccountId)}",
                    payee = "",
                    category = category?.name ?: noCategory ?: "Перевод",
                    visual = visual(category, refs) ?: OperationAvatar.Transfer,
                    accountName = accountName(details.fromAccountId),
                    amount = from,
                    kind = AmountKind.Transfer,
                    secondary = to.takeIf { it.currency != from.currency },
                )
            }
            is OperationDetails.Debt -> Shape(
                title = if (person == null) "Долг" else "Долг: $person",
                payee = "",
                category = category?.name ?: noCategory ?: "Долг",
                visual = visual(category, refs) ?: OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite),
                accountName = accountName(details.accountId),
                amount = money(details.accountId, details.amountMinor),
                kind = if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income,
                secondary = null,
            )
        }
    }

    private fun visual(category: Category?, refs: TableRefs): OperationAvatar? =
        category?.let { categoryVisualOf(it, refs.names.categories) }?.let { OperationAvatar.Category(it.icon, it.color) }

    private fun tagLabels(ids: Set<TagId>, refs: TableRefs): List<TagLabel> =
        if (ids.isEmpty()) emptyList() else ids.mapNotNull(refs.names.tags::get).sortedBy { it.name }.map { TagLabel(it.name, tagColorOf(it.id)) }

    private fun mainMinor(money: Money, date: LocalDate, refs: TableRefs): Long? {
        val main = refs.mainCurrency
        if (main == null || money.currency == main) return money.amountMinor
        return (refs.rates?.invoke(money, main, date) as? Conversion.Converted)?.result?.amountMinor
    }

    private const val UNKNOWN = "—"
    private val UNKNOWN_CURRENCY = CurrencyCode("XXX")
}
