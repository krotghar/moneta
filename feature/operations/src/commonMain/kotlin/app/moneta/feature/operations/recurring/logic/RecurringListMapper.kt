package app.moneta.feature.operations.recurring.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.content
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.designsystem.format.RecurrenceText
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.recurringTitle
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.isOneTime
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

internal data class RecurringRowUi(
    val id: RecurringOperationId,
    val title: String,
    val subtitle: String,
    val avatar: OperationAvatar,
    val amount: Money,
    val amountKind: AmountKind,
    /** The second line under the amount: `ждёт с 28 ноя`, `сегодня`, `завтра`, `5 дек`, `завершена`. */
    val next: String,
    val schedule: String,
    /** The account the money leaves or comes to; of a transfer — the source. */
    val account: String,
    /** An occurrence of an earlier day still waits. */
    val overdue: Boolean,
)

/** One awaited date of a rule. */
internal data class UpcomingUi(val date: LocalDate, val row: PlannedRowUiContent)

internal data class RecurringListUi(
    val active: List<RecurringRowUi>,
    val finished: List<RecurringRowUi>,
    /** The nearest awaited dates of all rules, overdue ones first. */
    val upcoming: List<UpcomingUi> = emptyList(),
) {
    val isEmpty: Boolean get() = active.isEmpty() && finished.isEmpty()
}

/** The records around the rules: titles and avatars are built from them. */
internal class RecurringRefs(
    accounts: List<Account>,
    categories: List<Category>,
    payees: List<Payee>,
) {
    val accounts: Map<AccountId, Account> = accounts.associateBy { it.id }
    val categories: Map<CategoryId, Category> = categories.associateBy { it.id }
    val payees: Map<PayeeId, Payee> = payees.associateBy { it.id }

    fun accountName(id: AccountId): String = accounts[id]?.name ?: UNKNOWN

    fun money(id: AccountId, amountMinor: Long): Money = Money(amountMinor, accounts[id]?.currency ?: UNKNOWN_CURRENCY)

    private companion object {
        const val UNKNOWN = "—"
        val UNKNOWN_CURRENCY = CurrencyCode("XXX")
    }
}

internal object RecurringListMapper {
    private const val SEPARATOR = " · "
    private const val UPCOMING = 6

    /** Far enough for a yearly rule to show its date. */
    private const val UPCOMING_YEARS = 2

    private class Entry(val next: LocalDate?, val title: String, val row: RecurringRowUi)

    fun map(
        rules: List<RecurringOperation>,
        handled: Set<OccurrenceKey>,
        refs: RecurringRefs,
        today: LocalDate,
        /** The card of a wide window shows them; the phone does not spend time on two years of dates. */
        withUpcoming: Boolean = false,
    ): RecurringListUi {
        // One-time rules are future operations (7.6): they wait in the feed, not among the repeating ones.
        val live = rules.filter { it.meta.deletedAt == null && !it.isOneTime }
        val (finishedRules, activeRules) = live.partition { RecurringPlan.isFinished(it, handled, today) }
        val active = activeRules
            .map { rule ->
                val next = RecurringPlan.nextDue(rule, handled, today)
                Entry(next, title(rule, refs), row(rule, next, false, refs, today))
            }
            .sortedWith(compareBy<Entry> { it.next == null }.thenBy { it.next }.thenBy { it.title.lowercase() })
            .map { it.row }
        val finished = finishedRules
            .map { rule -> Entry(null, title(rule, refs), row(rule, null, true, refs, today)) }
            .sortedBy { it.title.lowercase() }
            .map { it.row }
        val awaited = if (withUpcoming) RecurringPlan.expected(live, handled, today.plus(UPCOMING_YEARS, DateTimeUnit.YEAR)) else emptyList()
        val upcoming = awaited
            .take(UPCOMING)
            .mapNotNull { upcoming(it, refs, today) }
        return RecurringListUi(active, finished, upcoming)
    }

    /** `null` when an account of the rule is unknown. */
    private fun upcoming(occurrence: PlannedOccurrence, refs: RecurringRefs, today: LocalDate): UpcomingUi? {
        val planned = PlannedOccurrenceUi.row(occurrence, today, PlannedLookup(refs.accounts, refs.categories, refs.payees))?.content() ?: return null
        // The list names the day of a coming date, not how often it comes.
        val badge = if (occurrence.date > today) RuDates.shortDate(occurrence.date, today) else planned.badge
        return UpcomingUi(occurrence.date, planned.copy(title = title(occurrence.rule, refs), badge = badge))
    }

    fun title(rule: RecurringOperation, refs: RecurringRefs): String = title(rule.details, rule.comment, refs)

    fun title(details: OperationDetails, comment: String?, refs: RecurringRefs): String =
        recurringTitle(details, comment, refs.categories, { refs.payees[it]?.name }, withGroup = false, refs::accountName)

    private fun row(rule: RecurringOperation, next: LocalDate?, finished: Boolean, refs: RecurringRefs, today: LocalDate): RecurringRowUi {
        val schedule = RecurrenceText.describe(rule.rule)
        val subtitle = when {
            finished -> schedule + SEPARATOR + RecurrenceText.ending(rule.rule)
            rule.details is OperationDetails.Transfer -> schedule
            else -> schedule + SEPARATOR + refs.accountName(rule.details.primaryAccountId())
        }
        val (amount, kind) = amountOf(rule.details, refs)
        return RecurringRowUi(
            id = rule.id,
            title = title(rule, refs),
            subtitle = subtitle,
            avatar = avatar(rule.details, refs),
            amount = amount,
            amountKind = kind,
            next = RecurrenceText.nextLabel(next, today, finished),
            schedule = schedule,
            account = refs.accountName(rule.details.primaryAccountId()),
            overdue = next != null && next < today,
        )
    }

    private fun amountOf(details: OperationDetails, refs: RecurringRefs): Pair<Money, AmountKind> = when (details) {
        is OperationDetails.Expense -> refs.money(details.accountId, details.amountMinor) to AmountKind.Expense
        is OperationDetails.Income -> refs.money(details.accountId, details.amountMinor) to AmountKind.Income
        is OperationDetails.Transfer -> refs.money(details.fromAccountId, details.fromAmountMinor) to AmountKind.Transfer
        is OperationDetails.Debt ->
            refs.money(details.accountId, details.amountMinor) to if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income
    }

    private fun avatar(details: OperationDetails, refs: RecurringRefs): OperationAvatar = when (details) {
        is OperationDetails.Transfer -> OperationAvatar.Transfer
        is OperationDetails.Debt -> OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite)
        is OperationDetails.Expense -> categoryAvatar(details.categoryId, refs)
        is OperationDetails.Income -> categoryAvatar(details.categoryId, refs)
    }

    private fun categoryAvatar(categoryId: CategoryId?, refs: RecurringRefs): OperationAvatar {
        val category = categoryId?.let(refs.categories::get) ?: return OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
        return categoryVisualOf(category, refs.categories).let { OperationAvatar.Category(it.icon, it.color) }
    }
}
