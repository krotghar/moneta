package app.moneta.feature.sync

import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.TagRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** The tag the server puts on every operation a connected assistant records. */
private const val ASSISTANT_TAG = "ai"

/** How many live operations of the month of [date] the assistants recorded. */
internal suspend fun assistantOperationCount(date: LocalDate, tags: TagRepository, operations: OperationRepository): Int {
    val tag = tags.findByName(ASSISTANT_TAG) ?: return 0
    val from = LocalDate(date.year, date.month, 1)
    val to = from.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
    return operations.observeOperations(OperationFilter(tagId = tag, from = from, to = to)).first().size
}
