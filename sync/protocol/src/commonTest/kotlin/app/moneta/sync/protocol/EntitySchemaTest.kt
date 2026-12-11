package app.moneta.sync.protocol

import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.entity.SyncKeys
import app.moneta.sync.protocol.entity.ValidationError
import app.moneta.sync.protocol.entity.validate
import app.moneta.sync.protocol.entity.validateNew
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

private const val UUID_1 = "00000000-0000-0000-0000-000000000001"
private const val UUID_2 = "00000000-0000-0000-0000-000000000002"
private val stamp = Hlc(1_000, 0, "devA")

private val payee = EntitySchemas.of(EntityType.PAYEE)
private val operation = EntitySchemas.of(EntityType.OPERATION)
private val recurring = EntitySchemas.of(EntityType.RECURRING_OPERATION)

private val expenseValues: Map<String, JsonElement> = mapOf(
    "kind" to JsonPrimitive("EXPENSE"),
    "outcomeAccountId" to JsonPrimitive(UUID_1),
    "outcomeAmount" to JsonPrimitive(100L),
    "incomeAccountId" to JsonNull,
    "incomeAmount" to JsonNull,
    "categoryId" to JsonPrimitive(UUID_2),
    "payeeId" to JsonNull,
)
private val incomeValues: Map<String, JsonElement> = mapOf(
    "kind" to JsonPrimitive("INCOME"),
    "outcomeAccountId" to JsonNull,
    "outcomeAmount" to JsonNull,
    "incomeAccountId" to JsonPrimitive(UUID_1),
    "incomeAmount" to JsonPrimitive(100L),
)
private val transferValues: Map<String, JsonElement> = mapOf(
    "kind" to JsonPrimitive("TRANSFER"),
    "outcomeAccountId" to JsonPrimitive(UUID_1),
    "outcomeAmount" to JsonPrimitive(100L),
    "incomeAccountId" to JsonPrimitive(UUID_2),
    "incomeAmount" to JsonPrimitive(100L),
)
private val debtValues: Map<String, JsonElement> = mapOf(
    "kind" to JsonPrimitive("DEBT"),
    "outcomeAccountId" to JsonPrimitive(UUID_1),
    "outcomeAmount" to JsonPrimitive(100L),
    "payeeId" to JsonPrimitive(UUID_2),
)
private val receivedDebtValues: Map<String, JsonElement> = mapOf(
    "kind" to JsonPrimitive("DEBT"),
    "incomeAccountId" to JsonPrimitive(UUID_1),
    "incomeAmount" to JsonPrimitive(100L),
    "payeeId" to JsonPrimitive(UUID_2),
)

private val account = EntitySchemas.of(EntityType.ACCOUNT)

private fun fields(vararg pairs: Pair<String, JsonElement>): Map<String, FieldValue> =
    pairs.associate { (name, value) -> name to FieldValue(value, stamp) }

private val originalNull = arrayOf(
    "originalAmount" to JsonNull, "originalCurrency" to JsonNull, "conversionSource" to JsonNull,
)
private val validOperationShape = arrayOf(
    "kind" to JsonPrimitive("EXPENSE"),
    "outcomeAccountId" to JsonPrimitive(UUID_1),
    "outcomeAmount" to JsonPrimitive(100L),
    "incomeAccountId" to JsonNull,
    "incomeAmount" to JsonNull,
    "categoryId" to JsonNull,
    "payeeId" to JsonNull,
    *originalNull,
)
private val recurrenceWeekly = arrayOf(
    "startDate" to JsonPrimitive("2030-05-17"),
    "endDate" to JsonNull,
    "intervalUnit" to JsonPrimitive("WEEK"),
    "intervalStep" to JsonPrimitive(1),
    "weekdays" to JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(3))),
    "monthDay" to JsonNull,
    "occurrenceCount" to JsonNull,
)
private val loanTermsNone = arrayOf(
    "termsInterestRate" to JsonNull, "termsStartDate" to JsonNull, "termsPeriodCount" to JsonNull,
    "termsPeriodUnit" to JsonNull, "termsCapitalization" to JsonNull, "termsPayoffStep" to JsonNull,
    "termsPayoffUnit" to JsonNull,
)

private val goalNone = arrayOf("goalAmount" to JsonNull, "goalDate" to JsonNull)
private val loanPlanNone = arrayOf("loanAmount" to JsonNull, "loanPaymentKind" to JsonNull, "loanPayment" to JsonNull)
private val planningNone = arrayOf(*goalNone, *loanPlanNone)

class EntitySchemaTest {

    @Test
    fun `WHEN looking up every entity type EXPECT a schema for each`() {
        // Prepare
        val expected = EntityType.entries.toSet()

        // Do
        val actual = EntityType.entries.map { EntitySchemas.of(it).type }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reading payee field names EXPECT names from the DTO descriptor`() {
        // Prepare
        val expected = setOf("name", "externalSource", "externalId", "deletedAt")

        // Do
        val actual = payee.fieldNames

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN validating a correct payee EXPECT no error`() {
        // Prepare
        val fields = mapOf("name" to FieldValue(JsonPrimitive("Cafe"), stamp), "deletedAt" to FieldValue(JsonNull, stamp))

        // Do
        val actual = payee.validate(UUID_1, fields)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN field is unknown EXPECT UNKNOWN_FIELD`() {
        // Prepare
        val fields = mapOf("nickname" to FieldValue(JsonPrimitive("x"), stamp))
        val expected = RejectReason.UNKNOWN_FIELD

        // Do
        val actual = payee.validate(UUID_1, fields)?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field value has a wrong type EXPECT INVALID_VALUE`() {
        // Prepare
        val fields = mapOf("deletedAt" to FieldValue(JsonPrimitive("abc"), stamp))
        val expected = RejectReason.INVALID_VALUE

        // Do
        val actual = payee.validate(UUID_1, fields)?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal move has an amount or an operation EXPECT no error`() {
        // Prepare
        val move = EntitySchemas.of(EntityType.GOAL_MOVE)
        val byAmount = fields("goalId" to JsonPrimitive(UUID_2), "date" to JsonPrimitive("2026-12-01"), "amount" to JsonPrimitive(-500L), "operationId" to JsonNull)
        val byOperation = fields("goalId" to JsonPrimitive(UUID_2), "date" to JsonPrimitive("2026-12-01"), "amount" to JsonNull, "operationId" to JsonPrimitive(UUID_1))
        val expected = listOf<ValidationError?>(null, null, null, null)

        // Do
        val actual = listOf(move.validate(UUID_1, byAmount), move.validateNew(byAmount), move.validate(UUID_1, byOperation), move.validateNew(byOperation))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal move has both, neither or a zero amount EXPECT INVALID_VALUE`() {
        // Prepare
        val move = EntitySchemas.of(EntityType.GOAL_MOVE)
        val goalId = "goalId" to JsonPrimitive(UUID_2)
        val date = "date" to JsonPrimitive("2026-12-01")
        val expected = listOf(RejectReason.INVALID_VALUE, RejectReason.INVALID_VALUE, RejectReason.INVALID_VALUE)

        // Do
        val actual = listOf(
            fields(goalId, date, "amount" to JsonPrimitive(500L), "operationId" to JsonPrimitive(UUID_1)),
            fields(goalId, date, "amount" to JsonNull, "operationId" to JsonNull),
            fields(goalId, date, "amount" to JsonPrimitive(0L), "operationId" to JsonNull),
        ).map { move.validate(UUID_1, it)?.reason }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal without name or with zero target EXPECT INVALID_VALUE`() {
        // Prepare
        val goal = EntitySchemas.of(EntityType.SAVINGS_GOAL)
        val expected = listOf(RejectReason.INVALID_VALUE, RejectReason.INVALID_VALUE)

        // Do
        val actual = listOf(
            fields("name" to JsonPrimitive(" ")),
            fields("targetAmount" to JsonPrimitive(0L)),
        ).map { goal.validate(UUID_1, it)?.reason }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only half of an atomic group is sent EXPECT INCOMPLETE_GROUP`() {
        // Prepare
        val fields = mapOf("externalSource" to FieldValue(JsonPrimitive("ZENMONEY"), stamp))
        val expected = RejectReason.INCOMPLETE_GROUP

        // Do
        val actual = payee.validate(UUID_1, fields)?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only part of the shape group is sent EXPECT INCOMPLETE_GROUP`() {
        // Prepare
        val fields = mapOf("kind" to FieldValue(JsonPrimitive("EXPENSE"), stamp))
        val expected = RejectReason.INCOMPLETE_GROUP

        // Do
        val actual = recurring.validate(UUID_1, fields)?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN exchange rate source is not MANUAL EXPECT NOT_SYNCED`() {
        // Prepare
        val fields = mapOf("source" to FieldValue(JsonPrimitive("CBA"), stamp))
        val expected = RejectReason.NOT_SYNCED

        // Do
        val actual = EntitySchemas.of(EntityType.EXCHANGE_RATE).validate("2030-05-17|USD|AMD", fields)?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN exchange rate source is MANUAL EXPECT no error`() {
        // Prepare
        val fields = mapOf("source" to FieldValue(JsonPrimitive("MANUAL"), stamp), "rate" to FieldValue(JsonPrimitive(4_000_000_000_000L), stamp))

        // Do
        val actual = EntitySchemas.of(EntityType.EXCHANGE_RATE).validate("2030-05-17|USD|AMD", fields)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN setting key is not synced EXPECT NOT_SYNCED`() {
        // Prepare
        val fields = mapOf("value" to FieldValue(JsonPrimitive("2030-05-01"), stamp))
        val expected = RejectReason.NOT_SYNCED

        // Do
        val actual = EntitySchemas.of(EntityType.SETTING).validate("last_import_at", fields)?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN setting key is synced EXPECT no error`() {
        // Prepare
        val fields = mapOf("value" to FieldValue(JsonPrimitive("AMD"), stamp))

        // Do
        val actual = EntitySchemas.of(EntityType.SETTING).validate("main_currency", fields)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN operation id is not a UUID EXPECT INVALID_ID`() {
        // Prepare
        val expected = RejectReason.INVALID_ID

        // Do
        val actual = operation.validate("not-a-uuid", emptyMap())?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN building natural keys EXPECT documented formats`() {
        // Prepare
        val expected = listOf(
            "$UUID_1|2030-05", UUID_1, "2030-05-17|USD|AMD", "main_currency", "pattern-key", "$UUID_1|2030-05-17",
        )

        // Do
        val actual = listOf(
            SyncKeys.budgetAllocation(UUID_1, "2030-05"),
            SyncKeys.categoryGoal(UUID_1),
            SyncKeys.exchangeRate("2030-05-17", "USD", "AMD"),
            SyncKeys.setting("main_currency"),
            SyncKeys.hiddenRecurringPattern("pattern-key"),
            SyncKeys.recurringOccurrence(UUID_1, "2030-05-17"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN validating ids built by SyncKeys EXPECT every one accepted`() {
        // Prepare
        val expected = listOf<ValidationError?>(null, null, null)

        // Do
        val actual = listOf(
            EntitySchemas.of(EntityType.BUDGET_ALLOCATION).validate(SyncKeys.budgetAllocation(UUID_1, "2030-05"), emptyMap()),
            EntitySchemas.of(EntityType.EXCHANGE_RATE).validate(SyncKeys.exchangeRate("2030-05-17", "USD", "AMD"), emptyMap()),
            EntitySchemas.of(EntityType.RECURRING_OCCURRENCE).validate(SyncKeys.recurringOccurrence(UUID_1, "2030-05-17"), emptyMap()),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checking an expense EXPECT consistent`() {
        // Prepare
        val expected = true

        // Do
        val actual = operation.isShapeConsistent(expenseValues)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checking an income EXPECT consistent`() {
        // Prepare
        val expected = true

        // Do
        val actual = operation.isShapeConsistent(incomeValues)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checking a transfer EXPECT consistent`() {
        // Prepare
        val expected = true

        // Do
        val actual = operation.isShapeConsistent(transferValues)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checking a debt EXPECT consistent`() {
        // Prepare
        val expected = true

        // Do
        val actual = operation.isShapeConsistent(debtValues)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense also has an income pair EXPECT inconsistent`() {
        // Prepare
        val values = transferValues + ("kind" to JsonPrimitive("EXPENSE"))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is set without amount EXPECT inconsistent`() {
        // Prepare
        val values = expenseValues + ("outcomeAmount" to JsonNull)
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer has a payee EXPECT inconsistent`() {
        // Prepare
        val values = transferValues + ("payeeId" to JsonPrimitive(UUID_2))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt has a category EXPECT consistent`() {
        // Prepare
        val values = debtValues + ("categoryId" to JsonPrimitive(UUID_2))
        val expected = true

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN received debt has a category EXPECT inconsistent`() {
        // Prepare
        val values = receivedDebtValues + ("categoryId" to JsonPrimitive(UUID_2))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt has no payee EXPECT inconsistent`() {
        // Prepare
        val values = debtValues + ("payeeId" to JsonNull)
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer has original amount EXPECT inconsistent`() {
        // Prepare
        val values = transferValues + ("originalAmount" to JsonPrimitive(5L))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind is unknown EXPECT inconsistent`() {
        // Prepare
        val values = expenseValues + ("kind" to JsonPrimitive("GIFT"))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring expense has no sides EXPECT inconsistent`() {
        // Prepare
        val values: Map<String, JsonElement> = mapOf("kind" to JsonPrimitive("EXPENSE"))
        val expected = false

        // Do
        val actual = recurring.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN required field is explicit null EXPECT INVALID_VALUE`() {
        // Prepare
        val expected = RejectReason.INVALID_VALUE

        // Do
        val actual = payee.validate(UUID_1, fields("name" to JsonNull))?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation reconciled flag is boolean EXPECT no error`() {
        // Prepare
        val fields = fields("reconciled" to JsonPrimitive(true))

        // Do
        val actual = operation.validate(UUID_1, fields)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN operation reconciled flag is null EXPECT INVALID_VALUE`() {
        // Prepare
        val expected = RejectReason.INVALID_VALUE

        // Do
        val actual = operation.validate(UUID_1, fields("reconciled" to JsonNull))?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new record lacks a required field EXPECT validateNew reports it`() {
        // Prepare
        val expected = RejectReason.INVALID_VALUE

        // Do
        val actual = payee.validateNew(fields("deletedAt" to JsonNull))?.reason

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new record has all required fields EXPECT validateNew passes`() {
        // Prepare
        val expected = null

        // Do
        val actual = payee.validateNew(fields("name" to JsonPrimitive("Cafe")))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reference is not a UUID EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(validOperationShape.toMap() + ("outcomeAccountId" to JsonPrimitive("acc1"))).toList().toTypedArray())

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN date does not exist in the calendar EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("date" to JsonPrimitive("2030-02-30"))

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN a number is sent in quotes EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("startBalance" to JsonPrimitive("100"))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN a boolean is sent in quotes EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("inBudget" to JsonPrimitive("true"))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN enum value is unknown EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("type" to JsonPrimitive("WALLET"))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN amount is not positive EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(validOperationShape.toMap() + ("outcomeAmount" to JsonPrimitive(0L))).toList().toTypedArray())

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN incoming operation shape is inconsistent EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(validOperationShape.toMap() + ("kind" to JsonPrimitive("TRANSFER"))).toList().toTypedArray())

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN a consistent operation is validated EXPECT no error`() {
        // Prepare
        val values = fields(*validOperationShape, "date" to JsonPrimitive("2030-05-17"))

        // Do
        val actual = operation.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN original amount comes without currency EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(validOperationShape.toMap() + ("originalAmount" to JsonPrimitive(5L))).toList().toTypedArray())

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN tag ids are not sorted EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("tagIds" to JsonArray(listOf(JsonPrimitive(UUID_2), JsonPrimitive(UUID_1))))

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN tag ids repeat EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("tagIds" to JsonArray(listOf(JsonPrimitive(UUID_1), JsonPrimitive(UUID_1))))

        // Do
        val actual = operation.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN sorted tag ids are sent EXPECT no error`() {
        // Prepare
        val values = fields("tagIds" to JsonArray(listOf(JsonPrimitive(UUID_1), JsonPrimitive(UUID_2))))

        // Do
        val actual = operation.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN weekly rule is valid EXPECT no error`() {
        // Prepare
        val values = fields(*recurrenceWeekly)

        // Do
        val actual = recurring.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN weekday is out of range EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(recurrenceWeekly.toMap() + ("weekdays" to JsonArray(listOf(JsonPrimitive(8))))).toList().toTypedArray())

        // Do
        val actual = recurring.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN rule has both end date and count EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(
            *(recurrenceWeekly.toMap() + ("endDate" to JsonPrimitive("2030-06-01")) + ("occurrenceCount" to JsonPrimitive(3))).toList().toTypedArray(),
        )

        // Do
        val actual = recurring.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN month day is set on a weekly rule EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(recurrenceWeekly.toMap() + ("monthDay" to JsonPrimitive(5))).toList().toTypedArray())

        // Do
        val actual = recurring.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN rule ends before it starts EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(recurrenceWeekly.toMap() + ("endDate" to JsonPrimitive("2030-05-01"))).toList().toTypedArray())

        // Do
        val actual = recurring.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN month day is above 31 EXPECT INVALID_VALUE`() {
        // Prepare
        val monthly = recurrenceWeekly.toMap() + mapOf(
            "intervalUnit" to JsonPrimitive("MONTH"), "weekdays" to JsonNull, "monthDay" to JsonPrimitive(32),
        )
        val values = fields(*monthly.toList().toTypedArray())

        // Do
        val actual = recurring.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN only part of the rule is sent EXPECT INCOMPLETE_GROUP`() {
        // Prepare
        val values = fields("endDate" to JsonPrimitive("2030-06-01"))

        // Do
        val actual = recurring.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INCOMPLETE_GROUP, actual)
    }

    @Test
    fun `WHEN loan rate comes without start date EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(loanTermsNone.toMap() + ("termsInterestRate" to JsonPrimitive(120_000_000_000L))).toList().toTypedArray())

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN loan period comes without rate EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields(*(loanTermsNone.toMap() + ("termsPeriodCount" to JsonPrimitive(12))).toList().toTypedArray())

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN loan terms are complete EXPECT no error`() {
        // Prepare
        val terms = loanTermsNone.toMap() + mapOf(
            "termsInterestRate" to JsonPrimitive(120_000_000_000L), "termsStartDate" to JsonPrimitive("2030-05-17"),
        )

        // Do
        val actual = account.validate(UUID_1, fields(*terms.toList().toTypedArray()))

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN allocation fields do not match its key EXPECT INVALID_ID`() {
        // Prepare
        val values = fields("categoryId" to JsonPrimitive(UUID_2))

        // Do
        val actual = EntitySchemas.of(EntityType.BUDGET_ALLOCATION).validate("$UUID_1|2030-05", values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_ID, actual)
    }

    @Test
    fun `WHEN exchange rate date does not match its key EXPECT INVALID_ID`() {
        // Prepare
        val values = fields("date" to JsonPrimitive("2030-05-18"))

        // Do
        val actual = EntitySchemas.of(EntityType.EXCHANGE_RATE).validate("2030-05-17|USD|AMD", values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_ID, actual)
    }

    @Test
    fun `WHEN goal category does not match its id EXPECT INVALID_ID`() {
        // Prepare
        val values = fields("categoryId" to JsonPrimitive(UUID_2))

        // Do
        val actual = EntitySchemas.of(EntityType.CATEGORY_GOAL).validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_ID, actual)
    }

    @Test
    fun `WHEN occurrence date does not match its key EXPECT INVALID_ID`() {
        // Prepare
        val values = fields("date" to JsonPrimitive("2030-05-18"))

        // Do
        val actual = EntitySchemas.of(EntityType.RECURRING_OCCURRENCE).validate("$UUID_1|2030-05-17", values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_ID, actual)
    }

    @Test
    fun `WHEN setting value has a wrong format EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("value" to JsonPrimitive("amd"))

        // Do
        val actual = EntitySchemas.of(EntityType.SETTING).validate("main_currency", values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN posted occurrence has no operation EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("state" to JsonPrimitive("POSTED"), "operationId" to JsonNull)

        // Do
        val actual = EntitySchemas.of(EntityType.RECURRING_OCCURRENCE).validate("$UUID_1|2030-05-17", values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN transfer goes to the same account EXPECT inconsistent`() {
        // Prepare
        val values = transferValues + ("incomeAccountId" to JsonPrimitive(UUID_1))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring debt has no payee EXPECT inconsistent`() {
        // Prepare
        val values = debtValues + ("payeeId" to JsonNull)
        val expected = false

        // Do
        val actual = recurring.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is zero EXPECT inconsistent`() {
        // Prepare
        val values = expenseValues + ("outcomeAmount" to JsonPrimitive(0L))
        val expected = false

        // Do
        val actual = operation.isShapeConsistent(values)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan period count is zero EXPECT accepted as the client accepts it`() {
        // Prepare
        val terms = loanTermsNone.toMap() + mapOf(
            "termsInterestRate" to JsonPrimitive(120_000_000_000L), "termsStartDate" to JsonPrimitive("2030-05-17"),
            "termsPeriodCount" to JsonPrimitive(0), "termsPayoffStep" to JsonPrimitive(0),
        )

        // Do
        val actual = account.validate(UUID_1, fields(*terms.toList().toTypedArray()))

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN loan period count is negative EXPECT accepted as the client accepts it`() {
        // Prepare
        val terms = loanTermsNone.toMap() + mapOf(
            "termsInterestRate" to JsonPrimitive(120_000_000_000L), "termsStartDate" to JsonPrimitive("2030-05-17"),
            "termsPeriodCount" to JsonPrimitive(-1),
        )

        // Do
        val actual = account.validate(UUID_1, fields(*terms.toList().toTypedArray()))

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN payee name is blank EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("name" to JsonPrimitive("  "))

        // Do
        val actual = payee.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN account comes without goal and loan plan fields EXPECT no error`() {
        // Prepare
        val values = fields("name" to JsonPrimitive("Card"))

        // Do
        val actual = account.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN account has complete goal and loan plan EXPECT no error`() {
        // Prepare
        val values = fields(
            "goalAmount" to JsonPrimitive(900_000L), "goalDate" to JsonPrimitive("2030-05-17"),
            "loanAmount" to JsonPrimitive(5_000_000L), "loanPaymentKind" to JsonPrimitive("DIFFERENTIATED"),
            "loanPayment" to JsonPrimitive(120_000L),
        )

        // Do
        val actual = account.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN account has goal without date and plan without payment EXPECT no error`() {
        // Prepare
        val values = fields(
            "goalAmount" to JsonPrimitive(900_000L), "goalDate" to JsonNull,
            "loanAmount" to JsonPrimitive(5_000_000L), "loanPaymentKind" to JsonPrimitive("ANNUITY"), "loanPayment" to JsonNull,
        )

        // Do
        val actual = account.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN account has all planning fields null EXPECT no error`() {
        // Prepare
        val values = fields(*planningNone)

        // Do
        val actual = account.validate(UUID_1, values)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN goal date comes without amount EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("goalAmount" to JsonNull, "goalDate" to JsonPrimitive("2030-05-17"))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN only goal amount is sent EXPECT INCOMPLETE_GROUP`() {
        // Prepare
        val values = fields("goalAmount" to JsonPrimitive(900_000L))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INCOMPLETE_GROUP, actual)
    }

    @Test
    fun `WHEN only loan amount is sent EXPECT INCOMPLETE_GROUP`() {
        // Prepare
        val values = fields("loanAmount" to JsonPrimitive(5_000_000L))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INCOMPLETE_GROUP, actual)
    }

    @Test
    fun `WHEN payment kind comes without loan amount EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("loanAmount" to JsonNull, "loanPaymentKind" to JsonPrimitive("ANNUITY"), "loanPayment" to JsonNull)

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN loan amount comes without payment kind EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("loanAmount" to JsonPrimitive(5_000_000L), "loanPaymentKind" to JsonNull, "loanPayment" to JsonNull)

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN payment kind is unknown EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("loanAmount" to JsonPrimitive(5_000_000L), "loanPaymentKind" to JsonPrimitive("BALLOON"), "loanPayment" to JsonNull)

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN goal amount is not positive EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("goalAmount" to JsonPrimitive(0L), "goalDate" to JsonNull)

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }

    @Test
    fun `WHEN loan payment is not positive EXPECT INVALID_VALUE`() {
        // Prepare
        val values = fields("loanAmount" to JsonPrimitive(5_000_000L), "loanPaymentKind" to JsonPrimitive("ANNUITY"), "loanPayment" to JsonPrimitive(-1L))

        // Do
        val actual = account.validate(UUID_1, values)?.reason

        // Check
        assertEquals(RejectReason.INVALID_VALUE, actual)
    }
}
