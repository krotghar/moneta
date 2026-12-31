package app.moneta.feature.operations.uncategorized

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetService
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.account.Account
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.operations.feed.FeedSums
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

internal data class UncategorizedRow(
    val operationId: OperationId,
    val title: String,
    val subtitle: String,
    /** In the account currency, unsigned, as the feed shows a spending. */
    val amount: Money,
)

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
    private const val TITLE = Words.NO_CATEGORY

    fun state(
        lines: List<BreakdownLine.OperationLine>,
        operations: List<Operation>,
        accounts: List<Account>,
        payees: List<Payee>,
        today: LocalDate,
    ): UncategorizedUiState {
        if (lines.isEmpty()) return UncategorizedUiState.EMPTY.copy(loaded = true)
        val byId = operations.associateBy { it.id }
        val accountNames = accounts.associate { it.id to it.name }
        val payeeNames = payees.associate { it.id to it.name }
        val rows = lines.map { line ->
            val operation = byId[line.operationId]
            val details = operation?.details
            val payee = details?.payeeId()?.let(payeeNames::get)
            val comment = operation?.comment?.takeIf { it.isNotBlank() }
            val kindTitle = when {
                details is OperationDetails.Transfer -> "Перевод на «${accountNames[details.toAccountId].orEmpty()}»"
                line.kind == OperationKind.DEBT -> "Дал в долг"
                else -> TITLE
            }
            UncategorizedRow(
                operationId = line.operationId,
                title = kindTitle,
                subtitle = listOfNotNull(payee, accountNames[line.accountId], comment).joinToString(" · "),
                amount = line.original,
            )
        }
        val currency = lines.first().amount.currency
        val sums = FeedSums(currency, rates = null)
        val days = lines.zip(rows).groupBy { it.first.date }.map { (date, ofDay) ->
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
    payees: PayeeRepository,
    today: TodaySource,
) : ViewModel() {
    val state: StateFlow<UncategorizedUiState> = combine(
        budget.observeUncategorized().catch { emit(emptyList()) },
        operations.observeOperations(),
        accounts.observeAccounts(includeArchived = true),
        payees.observePayees(),
        today.observeToday(),
    ) { lines, operationList, accountList, payeeList, day ->
        UncategorizedMapper.state(lines, operationList, accountList, payeeList, day)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UncategorizedUiState.EMPTY)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
