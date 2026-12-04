package app.moneta.sync.protocol

import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

private const val ID = "00000000-0000-0000-0000-000000000001"
private val t1 = Hlc(1_000, 0, "devA")
private val t2 = Hlc(2_000, 0, "devA")
private val t3 = Hlc(3_000, 0, "devB")
private val t4 = Hlc(4_000, 0, "devA")
private val tieA = Hlc(1_000, 0, "devA")
private val tieB = Hlc(1_000, 0, "devB")

private val operation = EntitySchemas.of(EntityType.OPERATION)
private val allocation = EntitySchemas.of(EntityType.BUDGET_ALLOCATION)
private val recurring = EntitySchemas.of(EntityType.RECURRING_OPERATION)
private val payee = EntitySchemas.of(EntityType.PAYEE)
private val account = EntitySchemas.of(EntityType.ACCOUNT)

private val recurrenceFields = listOf("startDate", "endDate", "intervalUnit", "intervalStep", "weekdays", "monthDay", "occurrenceCount")

private val shapeNames = listOf(
    "kind", "outcomeAccountId", "outcomeAmount", "incomeAccountId", "incomeAmount", "categoryId", "payeeId",
    "originalAmount", "originalCurrency", "conversionSource",
)

private val expenseShape = mapOf(
    "kind" to FieldValue(JsonPrimitive("EXPENSE"), t1),
    "outcomeAccountId" to FieldValue(JsonPrimitive("acc1"), t1),
    "outcomeAmount" to FieldValue(JsonPrimitive(100L), t1),
    "incomeAccountId" to FieldValue(JsonNull, t1),
    "incomeAmount" to FieldValue(JsonNull, t1),
    "categoryId" to FieldValue(JsonPrimitive("cat1"), t1),
    "payeeId" to FieldValue(JsonNull, t1),
    "originalAmount" to FieldValue(JsonNull, t1),
    "originalCurrency" to FieldValue(JsonNull, t1),
    "conversionSource" to FieldValue(JsonNull, t1),
)

private val incomeShapeAtT2 = expenseShape + mapOf(
    "kind" to FieldValue(JsonPrimitive("INCOME"), t2),
    "outcomeAccountId" to FieldValue(JsonNull, t2),
    "outcomeAmount" to FieldValue(JsonNull, t2),
    "incomeAccountId" to FieldValue(JsonPrimitive("acc1"), t2),
    "incomeAmount" to FieldValue(JsonPrimitive(100L), t2),
)

private val storedComment = SyncRecord(
    EntityType.OPERATION, ID, mapOf("comment" to FieldValue(JsonPrimitive("old"), t1)), 10, "author-a", 5,
)
private val incomingNewComment = SyncRecord(
    EntityType.OPERATION, ID, mapOf("comment" to FieldValue(JsonPrimitive("new"), t2)), 20, "author-b",
)

class RecordMergeTest {

    @Test
    fun `WHEN nothing is stored EXPECT incoming record as is`() {
        // Prepare
        val expected = incomingNewComment

        // Do
        val actual = RecordMerge.merge(null, incomingNewComment, operation).record

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incoming field is later EXPECT incoming value wins`() {
        // Prepare
        val expected = FieldValue(JsonPrimitive("new"), t2)

        // Do
        val actual = RecordMerge.merge(storedComment, incomingNewComment, operation).record.fields["comment"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stored field is later EXPECT stored value wins`() {
        // Prepare
        val stored = storedComment.copy(fields = mapOf("comment" to FieldValue(JsonPrimitive("newest"), t3)))
        val expected = FieldValue(JsonPrimitive("newest"), t3)

        // Do
        val actual = RecordMerge.merge(stored, incomingNewComment, operation).record.fields["comment"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sides edit different fields EXPECT both edits kept`() {
        // Prepare
        val incoming = incomingNewComment.copy(fields = mapOf("date" to FieldValue(JsonPrimitive("2030-05-17"), t2)))
        val expected = mapOf(
            "comment" to FieldValue(JsonPrimitive("old"), t1),
            "date" to FieldValue(JsonPrimitive("2030-05-17"), t2),
        )

        // Do
        val actual = RecordMerge.merge(storedComment, incoming, operation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same change is merged twice EXPECT no changed fields`() {
        // Prepare
        val once = RecordMerge.merge(storedComment, incomingNewComment, operation).record
        val expected = emptySet<String>()

        // Do
        val actual = RecordMerge.merge(once, incomingNewComment, operation).changedFields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field is changed EXPECT its name in changed fields`() {
        // Prepare
        val expected = setOf("comment")

        // Do
        val actual = RecordMerge.merge(storedComment, incomingNewComment, operation).changedFields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stamps differ only by node EXPECT bigger node wins`() {
        // Prepare
        val stored = storedComment.copy(fields = mapOf("comment" to FieldValue(JsonPrimitive("from A"), tieA)))
        val incoming = incomingNewComment.copy(fields = mapOf("comment" to FieldValue(JsonPrimitive("from B"), tieB)))
        val expected = FieldValue(JsonPrimitive("from B"), tieB)

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields["comment"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN equal stamps carry different values EXPECT the same result in both merge orders`() {
        // Prepare
        val x = SyncRecord(EntityType.OPERATION, ID, mapOf("comment" to FieldValue(JsonPrimitive("x"), t1)), 1, "a")
        val y = SyncRecord(EntityType.OPERATION, ID, mapOf("comment" to FieldValue(JsonPrimitive("y"), t1)), 1, "a")
        val expected = RecordMerge.merge(x, y, operation).record.fields

        // Do
        val actual = RecordMerge.merge(y, x, operation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deletion meets a later edit of another field EXPECT record stays deleted`() {
        // Prepare
        val stored = storedComment.copy(fields = storedComment.fields + ("deletedAt" to FieldValue(JsonPrimitive(5_000L), t1)))
        val expected = FieldValue(JsonPrimitive(5_000L), t1)

        // Do
        val actual = RecordMerge.merge(stored, incomingNewComment, operation).record.fields["deletedAt"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an earlier deletion arrives after a later edit EXPECT record becomes deleted`() {
        // Prepare
        val stored = storedComment.copy(fields = mapOf("comment" to FieldValue(JsonPrimitive("edited"), t3)))
        val incoming = incomingNewComment.copy(fields = mapOf("deletedAt" to FieldValue(JsonPrimitive(5_000L), t1)))
        val expected = FieldValue(JsonPrimitive(5_000L), t1)

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields["deletedAt"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore is later than deletion EXPECT deletion is cleared`() {
        // Prepare
        val stored = storedComment.copy(fields = mapOf("deletedAt" to FieldValue(JsonPrimitive(5_000L), t1)))
        val incoming = incomingNewComment.copy(fields = mapOf("deletedAt" to FieldValue(JsonNull, t3)))
        val expected = FieldValue(JsonNull, t3)

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields["deletedAt"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore is earlier than deletion EXPECT deletion stays`() {
        // Prepare
        val stored = storedComment.copy(fields = mapOf("deletedAt" to FieldValue(JsonPrimitive(5_000L), t3)))
        val incoming = incomingNewComment.copy(fields = mapOf("deletedAt" to FieldValue(JsonNull, t2)))
        val expected = FieldValue(JsonPrimitive(5_000L), t3)

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields["deletedAt"]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount and currency are edited by different sides EXPECT the pair is not mixed`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.BUDGET_ALLOCATION, "$ID|2030-05",
            mapOf("amount" to FieldValue(JsonPrimitive(100L), t3), "currency" to FieldValue(JsonPrimitive("USD"), t1)),
            1, "a",
        )
        val incoming = stored.copy(
            fields = mapOf("amount" to FieldValue(JsonPrimitive(200L), t2), "currency" to FieldValue(JsonPrimitive("AMD"), t2)),
        )
        val expected = mapOf("amount" to FieldValue(JsonPrimitive(100L), t3), "currency" to FieldValue(JsonPrimitive("USD"), t1))

        // Do
        val actual = RecordMerge.merge(stored, incoming, allocation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one side edits category and the other amount EXPECT both edits kept`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.OPERATION, ID, expenseShape + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), t3)), 1, "a",
        )
        val incoming = stored.copy(fields = expenseShape + ("categoryId" to FieldValue(JsonPrimitive("cat2"), t2)))
        val expected = expenseShape + mapOf(
            "outcomeAmount" to FieldValue(JsonPrimitive(150L), t3),
            "categoryId" to FieldValue(JsonPrimitive("cat2"), t2),
        )

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields.filterKeys { it in shapeNames }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN inconsistent shape is merged and amount edit is later EXPECT the whole shape from the amount side`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.OPERATION, ID, expenseShape + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), t3)), 1, "a",
        )
        val incoming = stored.copy(fields = incomeShapeAtT2)
        val expected = stored.fields

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN inconsistent shape is merged and kind change is later EXPECT the whole shape from the kind side`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.OPERATION, ID, expenseShape + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), t3)), 1, "a",
        )
        val incoming = stored.copy(
            fields = incomeShapeAtT2 + mapOf(
                "kind" to FieldValue(JsonPrimitive("INCOME"), t4),
                "incomeAccountId" to FieldValue(JsonPrimitive("acc1"), t4),
                "incomeAmount" to FieldValue(JsonPrimitive(100L), t4),
            ),
        )
        val expected = incoming.fields

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incoming has other createdAt and authorId EXPECT stored ones kept`() {
        // Prepare
        val expected = Pair(10L, "author-a")

        // Do
        val record = RecordMerge.merge(storedComment, incomingNewComment, operation).record
        val actual = Pair(record.createdAt, record.authorId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring rule shape is edited by two sides EXPECT both edits kept`() {
        // Prepare
        val form = expenseShape.filterKeys { it in setOf("kind", "outcomeAccountId", "outcomeAmount", "incomeAccountId", "incomeAmount", "categoryId", "payeeId") }
        val stored = SyncRecord(EntityType.RECURRING_OPERATION, ID, form + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), t3)), 1, "a")
        val incoming = stored.copy(fields = form + ("categoryId" to FieldValue(JsonPrimitive("cat2"), t2)))
        val expected = form + mapOf(
            "outcomeAmount" to FieldValue(JsonPrimitive(150L), t3),
            "categoryId" to FieldValue(JsonPrimitive("cat2"), t2),
        )

        // Do
        val actual = RecordMerge.merge(stored, incoming, recurring).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurrence rule is edited by both sides EXPECT the rule from the later side whole`() {
        // Prepare
        val weekly = mapOf(
            "startDate" to FieldValue(JsonPrimitive("2030-05-01"), t1),
            "endDate" to FieldValue(JsonNull, t1),
            "intervalUnit" to FieldValue(JsonPrimitive("WEEK"), t1),
            "intervalStep" to FieldValue(JsonPrimitive(1), t1),
            "weekdays" to FieldValue(JsonPrimitive("1,3"), t1),
            "monthDay" to FieldValue(JsonNull, t1),
            "occurrenceCount" to FieldValue(JsonNull, t1),
        )
        val stored = SyncRecord(EntityType.RECURRING_OPERATION, ID, weekly + ("occurrenceCount" to FieldValue(JsonPrimitive(5), t3)), 1, "a")
        val incoming = stored.copy(
            fields = weekly + mapOf(
                "intervalUnit" to FieldValue(JsonPrimitive("MONTH"), t2),
                "monthDay" to FieldValue(JsonPrimitive(5), t2),
                "weekdays" to FieldValue(JsonNull, t2),
            ),
        )
        val expected = stored.fields

        // Do
        val actual = RecordMerge.merge(stored, incoming, recurring).record.fields.filterKeys { it in recurrenceFields }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN original amount and currency are edited by different sides EXPECT the group from the later side`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.OPERATION, ID,
            expenseShape + mapOf(
                "originalAmount" to FieldValue(JsonPrimitive(5L), t3),
                "originalCurrency" to FieldValue(JsonPrimitive("USD"), t1),
                "conversionSource" to FieldValue(JsonPrimitive("MANUAL"), t1),
            ),
            1, "a",
        )
        val incoming = stored.copy(
            fields = expenseShape + mapOf(
                "originalAmount" to FieldValue(JsonPrimitive(6L), t2),
                "originalCurrency" to FieldValue(JsonPrimitive("EUR"), t2),
                "conversionSource" to FieldValue(JsonPrimitive("CBA"), t2),
            ),
        )
        val expected = stored.fields.filterKeys { it.startsWith("original") || it == "conversionSource" }

        // Do
        val actual = RecordMerge.merge(stored, incoming, operation).record.fields.filterKeys { it.startsWith("original") || it == "conversionSource" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN external reference is edited by both sides EXPECT the pair from the later side`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.PAYEE, ID,
            mapOf("externalSource" to FieldValue(JsonPrimitive("ZENMONEY"), t1), "externalId" to FieldValue(JsonPrimitive("old"), t3)),
            1, "a",
        )
        val incoming = stored.copy(
            fields = mapOf("externalSource" to FieldValue(JsonPrimitive("ZENMONEY"), t2), "externalId" to FieldValue(JsonPrimitive("new"), t2)),
        )
        val expected = stored.fields

        // Do
        val actual = RecordMerge.merge(stored, incoming, payee).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shape conflict is merged in both orders EXPECT the same result`() {
        // Prepare
        val amountSide = SyncRecord(
            EntityType.OPERATION, ID, expenseShape + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), t3)), 1, "a",
        )
        val kindSide = amountSide.copy(fields = incomeShapeAtT2)
        val expected = RecordMerge.merge(amountSide, kindSide, operation).record.fields

        // Do
        val actual = RecordMerge.merge(kindSide, amountSide, operation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN groups tie on stamps with different values EXPECT the same result in both merge orders`() {
        // Prepare
        val x = SyncRecord(
            EntityType.BUDGET_ALLOCATION, "$ID|2030-05",
            mapOf("amount" to FieldValue(JsonPrimitive(100L), t1), "currency" to FieldValue(JsonPrimitive("USD"), t1)), 1, "a",
        )
        val y = x.copy(fields = mapOf("amount" to FieldValue(JsonPrimitive(200L), t1), "currency" to FieldValue(JsonPrimitive("AMD"), t1)))
        val expected = RecordMerge.merge(x, y, allocation).record.fields

        // Do
        val actual = RecordMerge.merge(y, x, allocation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group stamps differ only in the lesser fields EXPECT the same result in both merge orders`() {
        // Prepare
        val x = SyncRecord(
            EntityType.BUDGET_ALLOCATION, "$ID|2030-05",
            mapOf("amount" to FieldValue(JsonPrimitive(100L), t3), "currency" to FieldValue(JsonPrimitive("USD"), t1)), 1, "a",
        )
        val y = x.copy(fields = mapOf("amount" to FieldValue(JsonPrimitive(100L), t3), "currency" to FieldValue(JsonPrimitive("USD"), t2)))
        val expected = RecordMerge.merge(x, y, allocation).record.fields

        // Do
        val actual = RecordMerge.merge(y, x, allocation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sides edit different fields EXPECT the same result in both merge orders`() {
        // Prepare
        val other = incomingNewComment.copy(fields = mapOf("date" to FieldValue(JsonPrimitive("2030-05-17"), t3)))
        val expected = RecordMerge.merge(storedComment, other, operation).record.fields

        // Do
        val actual = RecordMerge.merge(other, storedComment, operation).record.fields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is stored EXPECT every incoming field reported as changed`() {
        // Prepare
        val expected = setOf("comment")

        // Do
        val actual = RecordMerge.merge(null, incomingNewComment, operation).changedFields

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switches to transfer while the other side edits expense amount EXPECT a transfer with the later amount`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.OPERATION, ID, expenseShape + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), t3)), 1, "a",
        )
        val transfer = expenseShape + mapOf(
            "kind" to FieldValue(JsonPrimitive("TRANSFER"), t2),
            "incomeAccountId" to FieldValue(JsonPrimitive("acc2"), t2),
            "incomeAmount" to FieldValue(JsonPrimitive(100L), t2),
        )
        val expected = listOf(JsonPrimitive("TRANSFER"), JsonPrimitive(150L), JsonPrimitive(100L))

        // Do
        val merged = RecordMerge.merge(stored, stored.copy(fields = transfer), operation).record.fields
        val actual = listOf(merged.getValue("kind").v, merged.getValue("outcomeAmount").v, merged.getValue("incomeAmount").v)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account goal is edited by both sides EXPECT the goal from the later side whole`() {
        // Prepare
        val stored = SyncRecord(
            EntityType.ACCOUNT, ID,
            mapOf("goalAmount" to FieldValue(JsonPrimitive(100L), t1), "goalDate" to FieldValue(JsonPrimitive("2030-01-01"), t3)),
            1, "a",
        )
        val incoming = stored.copy(
            fields = mapOf("goalAmount" to FieldValue(JsonPrimitive(200L), t2), "goalDate" to FieldValue(JsonNull, t2)),
        )
        val expected = stored.fields

        // Do
        val actual = RecordMerge.merge(stored, incoming, account).record.fields

        // Check
        assertEquals(expected, actual)
    }
}
