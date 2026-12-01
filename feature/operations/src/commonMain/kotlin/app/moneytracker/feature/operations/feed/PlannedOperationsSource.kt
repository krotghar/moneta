package app.moneytracker.feature.operations.feed

import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Shown in the «Запланировано» block of the feed: a recurring operation that is due but not posted yet, or an
 * operation dated after today ([operationId] is set, the row opens it).
 */
data class PlannedOperation(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: String,
    val badge: String,
    val amount: Money,
    val amountKind: AmountKind,
    val operationId: OperationId? = null,
)

/** Where the feed takes planned operations from. Replaced by the recurring operations feature (3.1). */
fun interface PlannedOperationsSource {
    fun observe(): Flow<List<PlannedOperation>>
}

/** Default source: nothing is planned, the block is hidden. */
object NoPlannedOperations : PlannedOperationsSource {
    override fun observe(): Flow<List<PlannedOperation>> = flowOf(emptyList())
}
