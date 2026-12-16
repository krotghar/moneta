package app.moneta.feature.operations.feed

import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val occurrence = OccurrenceKey(
    RecurringOperationId(Uuid.parse("5f0c8a52-6d3e-4a8f-9b1e-2c7d4e6f8a90")),
    LocalDate(2026, 12, 10),
)

class FeedDetailTest {

    @Test
    fun `WHEN every kind of detail is encoded and decoded EXPECT the same detail back`() {
        // Prepare
        val details = listOf(
            FeedDetail.Operation(OperationId(Uuid.parse("0b6a1f3e-2c4d-4e5f-8a7b-9c0d1e2f3a4b"))),
            FeedDetail.New,
            FeedDetail.Planned(occurrence),
            FeedDetail.Post(occurrence, editPlanned = false),
            FeedDetail.Post(occurrence, editPlanned = true),
        )

        // Do
        val decoded = details.map { FeedDetail.decode(it.encode()) }

        // Check
        assertEquals(details, decoded)
    }

    @Test
    fun `WHEN «Провести» and «Изменить» of one occurrence are encoded EXPECT different texts`() {
        // Prepare
        val post = FeedDetail.Post(occurrence, editPlanned = false)
        val edit = FeedDetail.Post(occurrence, editPlanned = true)

        // Do
        val texts = setOf(post.encode(), edit.encode(), FeedDetail.Planned(occurrence).encode())

        // Check
        assertEquals(3, texts.size)
    }

    @Test
    fun `WHEN the text is null, unknown or broken EXPECT no detail`() {
        // Prepare
        val texts = listOf(null, "", "op", "op:not-a-uuid", "planned:${occurrence.recurringOperationId.value}", "post:x:2026-12-10", "new:1", "other:1")

        // Do
        val decoded = texts.map(FeedDetail::decode)

        // Check
        decoded.forEach { assertNull(it) }
    }
}
