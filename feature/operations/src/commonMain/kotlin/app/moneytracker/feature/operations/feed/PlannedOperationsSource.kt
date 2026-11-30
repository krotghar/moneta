package app.moneytracker.feature.operations.feed

import app.moneytracker.core.model.money.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** A recurring operation that is due but not posted yet; shown in the «Запланировано» block of the feed. */
data class PlannedOperation(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: String,
    val badge: String,
    val amount: Money,
    val income: Boolean,
)

/** Where the feed takes planned operations from. Replaced by the recurring operations feature (3.1). */
fun interface PlannedOperationsSource {
    fun observe(): Flow<List<PlannedOperation>>
}

/** Default source: nothing is planned, the block is hidden. */
object NoPlannedOperations : PlannedOperationsSource {
    override fun observe(): Flow<List<PlannedOperation>> = flowOf(emptyList())
}
