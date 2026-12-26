package app.moneta.feature.sync

import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.TagRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.datetime.YearMonth

/** The tag the server puts on every operation a connected assistant records. */
private const val ASSISTANT_TAG = "ai"

/** How many live operations of [month] the assistants recorded; follows both the tag and the operations. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun assistantOperationCount(month: YearMonth, tags: TagRepository, operations: OperationRepository): Flow<Int> =
    tags.observeTags()
        .map { found -> found.firstOrNull { it.name.trim().equals(ASSISTANT_TAG, ignoreCase = true) }?.id }
        .distinctUntilChanged()
        .flatMapLatest { tag ->
            if (tag == null) {
                flowOf(0)
            } else {
                val filter = OperationFilter(tagId = tag, from = month.firstDay, to = month.lastDay)
                operations.observeOperations(filter).map { it.size }
            }
        }
        .distinctUntilChanged()
