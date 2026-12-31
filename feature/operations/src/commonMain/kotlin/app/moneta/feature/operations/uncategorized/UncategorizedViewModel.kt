package app.moneta.feature.operations.uncategorized

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetService
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.feature.operations.feed.FeedMapper
import app.moneta.feature.operations.feed.FeedSums
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

/** [content] — the row as the feed draws the operation, with the badge of one to sort out. */
internal data class UncategorizedRow(val operationId: OperationId, val content: OperationRowUi)

/** [total] — what the day spent, transfers aside, «−12 400 ֏»; `null` without spending. */
internal data class UncategorizedDay(val title: String, val rows: List<UncategorizedRow>, val total: String? = null)

/** The spending of the budget that went past the envelopes (8.6); the feed shows [count] and [total] above its filters. */
internal data class UncategorizedUiState(
    val count: Int,
    /** Main currency, positive; `null` while nothing is left to sort out. */
    val total: Money?,
    val days: List<UncategorizedDay>,
    val ids: Set<OperationId>,
    /** The budget has answered: until then an empty list does not mean that all is sorted out. */
    val loaded: Boolean = false,
) {
    companion object {
        val EMPTY = UncategorizedUiState(0, null, emptyList(), emptySet())
    }
}

internal object UncategorizedMapper {
    fun state(
        lines: List<BreakdownLine.OperationLine>,
        operations: List<Operation>,
        accounts: List<Account>,
        categories: List<Category>,
        payees: List<Payee>,
        tags: List<Tag>,
        today: LocalDate,
        oneTimeRules: Set<RecurringOperationId> = emptySet(),
    ): UncategorizedUiState {
        if (lines.isEmpty()) return UncategorizedUiState.EMPTY.copy(loaded = true)
        val ids = lines.mapTo(mutableSetOf()) { it.operationId }
        val byId = FeedMapper.map(
            operations.filter { it.id in ids }, accounts, categories, payees, tags,
            mainCurrency = null, rates = null, today = today, oneTimeRules = oneTimeRules,
        ).flatMap { it.rows }.associateBy { it.operationId }
        // The lines and the operations come separately: a line waits for its operation.
        val shown = lines.mapNotNull { line -> byId[line.operationId]?.let { line to UncategorizedRow(line.operationId, it.content(TODO_BADGE)) } }
        val currency = lines.first().amount.currency
        val sums = FeedSums(currency, rates = null)
        val days = shown.groupBy { it.first.date }.map { (date, ofDay) ->
            val spent = ofDay.map { it.first }.filter { it.kind != OperationKind.TRANSFER }
            val total = spent.takeIf { it.isNotEmpty() }?.let {
                FeedSums.Total(-spent.map { it.amount }.sum(currency), approximate = spent.any { it.original.currency != currency })
            }
            UncategorizedDay(RuDates.dayHeader(date, today), ofDay.map { it.second }, total?.let { sums.text(it, AmountSign.Minus) })
        }
        return UncategorizedUiState(
            count = lines.size,
            total = -lines.map { it.amount }.sum(currency),
            days = days,
            ids = lines.map { it.operationId }.toSet(),
            loaded = true,
        )
    }
}

/** Operations without a category to sort out, from the budget start through today: the screen and the feed's line. */
internal class UncategorizedViewModel(
    budget: BudgetService,
    operations: OperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    tags: TagRepository,
    recurring: RecurringOperationRepository,
    today: TodaySource,
) : ViewModel() {
    private val names = combine(
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        tags.observeTags(),
        recurring.observeRecurringOperations().map { rules -> rules.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id } },
    ) { categoryList, payeeList, tagList, oneTime -> Names(categoryList, payeeList, tagList, oneTime) }

    val state: StateFlow<UncategorizedUiState> = combine(
        budget.observeUncategorized().catch { emit(emptyList()) },
        operations.observeOperations(),
        accounts.observeAccounts(includeArchived = true),
        names,
        today.observeToday(),
    ) { lines, operationList, accountList, names, day ->
        UncategorizedMapper.state(lines, operationList, accountList, names.categories, names.payees, names.tags, day, names.oneTimeRules)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UncategorizedUiState.EMPTY)

    private class Names(val categories: List<Category>, val payees: List<Payee>, val tags: List<Tag>, val oneTimeRules: Set<RecurringOperationId>)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
