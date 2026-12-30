package app.moneta.core.designsystem.mapping

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RecurrenceText
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.isOneTime
import kotlinx.datetime.LocalDate

/** A row of a planned occurrence: the feed and the account card draw it with `PlannedOperationRow`. */
data class PlannedRowUi(
    val key: OccurrenceKey,
    val title: String,
    val subtitle: String,
    val icon: String,
    val amount: Money,
    val amountKind: AmountKind,
    val date: LocalDate,
    val badge: String,
    /** «Пропустить» and «Провести» are on the row: the date has come or is overdue. */
    val actionable: Boolean,
    /** The date has passed and the occurrence still waits: the badge is drawn as late. */
    val overdue: Boolean = false,
    /** The colour of the sign, for the rows that show it as a category avatar. */
    val color: CategoryColor = CategoryColor.Graphite,
)

/** A line of the planned sheet: icon, [label] with an optional small [caption] and the [value] on the right. */
data class PlannedSheetLine(val icon: String, val label: String, val caption: String?, val value: String)

/** Content of the planned sheet (`PlannedSheetContent`). */
data class PlannedSheetUi(
    val title: String,
    val icon: String,
    val amount: Money,
    val amountKind: AmountKind,
    val lines: List<PlannedSheetLine>,
    /** The link line: `каждый месяц, 10-го · без окончания`; `null` for a one-time rule, which has «Изменить» instead. */
    val ruleText: String?,
    val hint: String,
)

/** Names the mapping needs; accounts and categories are looked up by id. */
class PlannedLookup(
    val accounts: Map<AccountId, Account>,
    val categories: Map<CategoryId, Category>,
    val payees: Map<PayeeId, Payee>,
) {
    companion object {
        fun of(accounts: List<Account>, categories: List<Category>, payees: List<Payee>) = PlannedLookup(
            accounts = accounts.associateBy { it.id },
            categories = categories.associateBy { it.id },
            payees = payees.associateBy { it.id },
        )
    }
}

/** Rows and the sheet of planned occurrences of recurring rules, shared by the feed and the account card. */
object PlannedOccurrenceUi {
    private const val NO_CATEGORY = Words.NO_CATEGORY
    private const val SEPARATOR = " · "
    private val HANDSHAKE = OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite)

    /**
     * The row of [occurrence]; `null` when an account of the rule is unknown. [forAccount] is the account card the
     * row is drawn in: a transfer then shows the side of that account, the subtitle leaves out that account, and a
     * coming occurrence shows its date instead of the frequency (the card has no day headers).
     */
    fun row(occurrence: PlannedOccurrence, today: LocalDate, lookup: PlannedLookup, forAccount: AccountId? = null): PlannedRowUi? {
        val rule = occurrence.rule
        val shape = shape(rule.details, rule.comment, lookup, forAccount) ?: return null
        val due = occurrence.isDue(today)
        return PlannedRowUi(
            key = occurrence.key,
            title = shape.title,
            subtitle = shape.subtitle,
            icon = shape.avatar.iconName,
            amount = shape.amount,
            amountKind = shape.kind,
            date = occurrence.date,
            badge = when {
                due -> RecurrenceText.dueBadge(occurrence.date, today)
                forAccount != null || rule.isOneTime -> RuDates.shortDate(occurrence.date, today)
                else -> RecurrenceText.frequencyBadge(rule.rule)
            },
            actionable = due,
            overdue = due && occurrence.date < today,
            color = (shape.avatar as? OperationAvatar.Category)?.color ?: CategoryColor.Graphite,
        )
    }

    /** The sheet of [occurrence]; `null` when an account of the rule is unknown. */
    fun sheet(occurrence: PlannedOccurrence, lookup: PlannedLookup): PlannedSheetUi? {
        val rule = occurrence.rule
        val details = rule.details
        val shape = shape(details, rule.comment, lookup, forAccount = null) ?: return null
        val lines = buildList {
            add(PlannedSheetLine("event", "Дата", if (rule.isOneTime) null else "по правилу", RuDates.dayWithWeekday(occurrence.date)))
            when (details) {
                is OperationDetails.Transfer -> {
                    add(PlannedSheetLine("credit_card", "Со счёта", null, lookup.accounts.getValue(details.fromAccountId).name))
                    add(PlannedSheetLine("credit_card", "На счёт", null, lookup.accounts.getValue(details.toAccountId).name))
                }
                is OperationDetails.Expense -> {
                    add(PlannedSheetLine("credit_card", "Счёт", null, lookup.accounts.getValue(details.accountId).name))
                    details.payeeId?.let(lookup.payees::get)?.let { add(PlannedSheetLine("storefront", "Получатель", null, it.name)) }
                }
                is OperationDetails.Income -> {
                    add(PlannedSheetLine("credit_card", "Счёт", null, lookup.accounts.getValue(details.accountId).name))
                    details.payeeId?.let(lookup.payees::get)?.let { add(PlannedSheetLine("storefront", "Отправитель", null, it.name)) }
                }
                is OperationDetails.Debt -> {
                    add(PlannedSheetLine("credit_card", "Счёт", null, lookup.accounts.getValue(details.accountId).name))
                    lookup.payees[details.counterpartyId]?.let { add(PlannedSheetLine("storefront", "Контрагент", null, it.name)) }
                }
            }
        }
        return PlannedSheetUi(
            title = shape.title,
            icon = shape.avatar.iconName,
            amount = shape.amount,
            amountKind = shape.kind,
            lines = lines,
            ruleText = if (rule.isOneTime) null else "${RecurrenceText.describe(rule.rule)}$SEPARATOR${RecurrenceText.ending(rule.rule)}",
            hint = hint(details, lookup),
        )
    }

    private class Shape(val title: String, val subtitle: String, val avatar: OperationAvatar, val amount: Money, val kind: AmountKind)

    private fun shape(details: OperationDetails, comment: String?, lookup: PlannedLookup, forAccount: AccountId?): Shape? = when (details) {
        is OperationDetails.Expense -> {
            val account = lookup.accounts[details.accountId]
            val category = details.categoryId?.let(lookup.categories::get)
            account?.let {
                Shape(
                    title = category?.let { c -> categoryPath(c, lookup.categories) } ?: NO_CATEGORY,
                    subtitle = join(details.payeeId?.let(lookup.payees::get)?.name, it.name.unless(it.id == forAccount), comment),
                    avatar = avatar(category, lookup.categories),
                    amount = Money(details.amountMinor, it.currency),
                    kind = AmountKind.Expense,
                )
            }
        }
        is OperationDetails.Income -> {
            val account = lookup.accounts[details.accountId]
            val category = details.categoryId?.let(lookup.categories::get)
            account?.let {
                Shape(
                    title = category?.let { c -> categoryPath(c, lookup.categories) } ?: NO_CATEGORY,
                    subtitle = join(details.payeeId?.let(lookup.payees::get)?.name, it.name.unless(it.id == forAccount), comment),
                    avatar = avatar(category, lookup.categories),
                    amount = Money(details.amountMinor, it.currency),
                    kind = AmountKind.Income,
                )
            }
        }
        is OperationDetails.Transfer -> {
            val from = lookup.accounts[details.fromAccountId]
            val to = lookup.accounts[details.toAccountId]
            if (from == null || to == null) {
                null
            } else {
                val money = if (forAccount == details.toAccountId) {
                    Money(details.toAmountMinor, to.currency)
                } else {
                    Money(details.fromAmountMinor, from.currency)
                }
                Shape(
                    title = "${from.name} → ${to.name}",
                    subtitle = join(details.categoryId?.let(lookup.categories::get)?.let { categoryPath(it, lookup.categories) }, comment),
                    avatar = OperationAvatar.Transfer,
                    amount = money,
                    kind = AmountKind.Transfer,
                )
            }
        }
        is OperationDetails.Debt -> {
            val account = lookup.accounts[details.accountId]
            val counterparty = lookup.payees[details.counterpartyId]?.name
            account?.let {
                Shape(
                    title = if (counterparty != null) "Долг · $counterparty" else "Долг",
                    subtitle = join(it.name.unless(it.id == forAccount), comment),
                    avatar = HANDSHAKE,
                    amount = Money(details.amountMinor, it.currency),
                    kind = if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income,
                )
            }
        }
    }

    /** The second sentence only for an expense with a category on a budget account: the envelope shows it. */
    private fun hint(details: OperationDetails, lookup: PlannedLookup): String {
        val base = "Пока не проведена, баланс счёта и бюджет не меняются."
        if (details !is OperationDetails.Expense) return base
        val account = lookup.accounts[details.accountId] ?: return base
        val category = details.categoryId?.let(lookup.categories::get) ?: return base
        if (!account.inBudget) return base
        val amount = formatAmount(Money(details.amountMinor, account.currency), AmountSign.None)
        return "$base У конверта «${category.name}» она видна справочно: «ожидается $amount»."
    }

    private fun avatar(category: Category?, byId: Map<CategoryId, Category>): OperationAvatar.Category =
        if (category == null) {
            OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
        } else {
            categoryVisualOf(category, byId).let { OperationAvatar.Category(it.icon, it.color) }
        }

    private fun String.unless(condition: Boolean): String? = takeUnless { condition }

    private fun join(vararg parts: String?): String = parts.filter { !it.isNullOrBlank() }.joinToString(SEPARATOR)
}
