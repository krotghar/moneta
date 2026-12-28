package app.moneta.feature.sync

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.DeletedOperation
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val aiTag = TagId(Uuid.fromLongs(0, 1))

private val aiTagRecord = Tag(
    aiTag, "ai", false, null,
    RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.fromLongs(0, 4))),
)

private val operation = Operation(
    id = OperationId(Uuid.fromLongs(0, 2)),
    date = LocalDate(2026, 12, 3),
    details = OperationDetails.Expense(AccountId(Uuid.fromLongs(0, 3)), 100, categoryId = null, payeeId = null),
    comment = null,
    tagIds = setOf(aiTag),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.fromLongs(0, 4))),
)

class AssistantOperationsTest {

    private var requestedFilter: OperationFilter? = null
    private val found = MutableStateFlow(listOf(operation, operation))
    private val known = MutableStateFlow(emptyList<Tag>())

    private val tags = object : TagRepository {
        override fun observeTags(includeArchived: Boolean): Flow<List<Tag>> = known
        override suspend fun findByName(name: String): TagId? = error("unused")
        override suspend fun create(input: TagInput, externalRef: ExternalRef?): TagId = error("unused")
        override suspend fun update(id: TagId, input: TagInput) = error("unused")
        override suspend fun delete(id: TagId) = error("unused")
        override suspend fun restore(id: TagId) = error("unused")
        override suspend fun findByExternalRef(ref: ExternalRef): Tag? = error("unused")
    }

    private val operations = object : OperationRepository {
        override fun observeOperations(filter: OperationFilter): Flow<List<Operation>> {
            requestedFilter = filter
            return found
        }

        override fun observeOperation(id: OperationId): Flow<Operation?> = error("unused")
        override suspend fun create(
            input: OperationInput,
            externalRef: ExternalRef?,
            originalPayee: String?,
            recurringOperationId: RecurringOperationId?,
        ): OperationId = error("unused")

        override suspend fun createAll(items: List<NewOperation>): List<OperationId> = error("unused")
        override suspend fun update(id: OperationId, input: OperationInput) = error("unused")
        override suspend fun updateAll(items: Map<OperationId, OperationInput>) = error("unused")
        override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?): List<Operation> =
            error("unused")

        override suspend fun delete(id: OperationId) = error("unused")
        override suspend fun restore(id: OperationId) = error("unused")
        override suspend fun deleteAll(ids: Set<OperationId>, accept: (Operation) -> Boolean) = error("unused")
        override suspend fun restoreAll(deleted: List<DeletedOperation>) = error("unused")
        override suspend fun markReconciled(ids: Set<OperationId>) = error("unused")
        override suspend fun setReconciled(ids: Set<OperationId>, reconciled: Boolean, accept: (Operation) -> Boolean) = error("unused")
        override suspend fun findByExternalRef(ref: ExternalRef): Operation? = error("unused")
    }

    @Test
    fun `WHEN the assistant tag exists EXPECT the operations of that month with it counted`() = runBlocking {
        // Prepare
        known.value = listOf(aiTagRecord)
        val month = YearMonth(2026, 12)

        // Do
        val actual = assistantOperationCount(month, tags, operations).first()

        // Check
        val expected = 2
        assertEquals(expected, actual)
        assertEquals(OperationFilter(tagId = aiTag, from = LocalDate(2026, 12, 1), to = LocalDate(2026, 12, 31)), requestedFilter)
    }

    @Test
    fun `WHEN the tag and more operations arrive EXPECT the count to follow them`() = runBlocking {
        // Prepare
        val counts = mutableListOf<Int>()
        val collecting = launch { assistantOperationCount(YearMonth(2026, 12), tags, operations).collect(counts::add) }
        repeat(5) { yield() }

        // Do
        known.value = listOf(aiTagRecord)
        repeat(5) { yield() }
        found.value = listOf(operation, operation, operation)
        repeat(5) { yield() }
        collecting.cancel()

        // Check
        val expected = listOf(0, 2, 3)
        assertEquals(expected, counts)
    }
}
