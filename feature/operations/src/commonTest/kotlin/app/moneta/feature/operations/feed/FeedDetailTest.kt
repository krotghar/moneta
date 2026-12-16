package app.moneta.feature.operations.feed

import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val occurrence = OccurrenceKey(
    RecurringOperationId(Uuid.parse("5f0c8a52-6d3e-4a8f-9b1e-2c7d4e6f8a90")),
    LocalDate(2026, 12, 10),
)
private val nextOccurrence = occurrence.copy(date = LocalDate(2027, 1, 10))
private val opened = OperationId(Uuid.parse("0b6a1f3e-2c4d-4e5f-8a7b-9c0d1e2f3a4b"))
private val other = OperationId(Uuid.parse("1c7b2a4f-3d5e-4f60-9b8c-0d1e2f3a4b5c"))

class FeedDetailTest {

    @Test
    fun `WHEN every kind of detail is encoded and decoded EXPECT the same detail back`() {
        // Prepare
        val expected = listOf(
            FeedDetail.Operation(opened),
            FeedDetail.New,
            FeedDetail.Planned(occurrence),
            FeedDetail.Post(occurrence, editPlanned = false),
            FeedDetail.Post(occurrence, editPlanned = true),
        )

        // Do
        val actual = expected.map { FeedDetail.decode(it.encode()) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text is null, unknown or broken EXPECT no detail`() {
        // Prepare
        val texts = listOf(null, "", "op", "op:not-a-uuid", "planned:${occurrence.recurringOperationId.value}", "post:x:2026-12-10", "new:1", "other:1")
        val expected = List(texts.size) { null }

        // Do
        val actual = texts.map(FeedDetail::decode)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the open operation or another one is deleted EXPECT only the open one closed`() {
        // Prepare
        val detail = FeedDetail.Operation(opened)
        val expected = listOf(null, detail, FeedDetail.New)

        // Do
        val actual = listOf(detail.afterDelete(opened), detail.afterDelete(other), FeedDetail.New.afterDelete(opened))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the occurrence of the card is no longer expected EXPECT the card closed and other details kept`() {
        // Prepare
        val card = FeedDetail.Planned(occurrence)
        val post = FeedDetail.Post(occurrence, editPlanned = false)
        val expected = listOf(card, null, post)

        // Do
        val actual = listOf(
            card.afterOccurrences(setOf(occurrence, nextOccurrence)),
            card.afterOccurrences(setOf(nextOccurrence)),
            post.afterOccurrences(emptySet()),
        )

        // Check
        assertEquals(expected, actual)
    }
}
