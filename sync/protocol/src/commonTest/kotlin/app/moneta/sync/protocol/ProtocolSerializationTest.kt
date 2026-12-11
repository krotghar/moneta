package app.moneta.sync.protocol

import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.BankRateDto
import app.moneta.sync.protocol.api.KnownTypesSerializer
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.OfficialRateSource
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

private const val ID = "00000000-0000-0000-0000-000000000001"
private val stamp = Hlc(1_000, 0, "devA")
private val record = SyncRecord(
    type = EntityType.PAYEE,
    id = ID,
    fields = mapOf(
        "name" to FieldValue(JsonPrimitive("Cafe"), stamp),
        "deletedAt" to FieldValue(JsonNull, stamp),
    ),
    createdAt = 1_000,
    authorId = "author",
)
private val pushRequest = PushRequest(listOf(record))
private val pullResponse = PullResponse(listOf(record.copy(revision = 7)), after = 7, hasMore = false, serverTime = 5_000)
private val session = SessionResponse("fam", "mem", "dev", Role.OWNER, "mt_placeholder", 5_000)
private val rates = RatesResponse(
    official = listOf(OfficialRateDto("2030-05-17", "USD", 4_001_200_000_000, OfficialRateSource.CBA, 5_000)),
    bank = listOf(BankRateDto("2030-05-17", "ACBA", "CASH", "USD", buy = 3_990_000_000_000, fetchedAt = 5_000)),
    after = 3,
    hasMore = true,
)
private val apiError = ApiError("device_revoked", "Device revoked")

private const val RECORD_JSON =
    """{"type":"PAYEE","id":"00000000-0000-0000-0000-000000000001","fields":{"name":{"v":"Cafe","t":"0000000001000-0000-devA"},"deletedAt":{"v":null,"t":"0000000001000-0000-devA"}},"createdAt":1000,"authorId":"author""""
private const val PUSH_JSON = """{"records":[$RECORD_JSON}]}"""
private const val PULL_JSON = """{"records":[$RECORD_JSON,"revision":7}],"after":7,"hasMore":false,"serverTime":5000}"""
private const val SESSION_JSON =
    """{"familyId":"fam","memberId":"mem","deviceId":"dev","role":"OWNER","token":"mt_placeholder","serverTime":5000}"""
private const val RATES_JSON =
    """{"official":[{"date":"2030-05-17","currency":"USD","rate":4001200000000,"source":"CBA","fetchedAt":5000}],"bank":[{"date":"2030-05-17","bank":"ACBA","type":"CASH","currency":"USD","buy":3990000000000,"fetchedAt":5000}],"after":3,"hasMore":true}"""
private const val ERROR_JSON = """{"error":"device_revoked","message":"Device revoked"}"""

class ProtocolSerializationTest {

    @Test
    fun `WHEN encoding push request EXPECT reference json`() {
        // Prepare
        val expected = PUSH_JSON

        // Do
        val actual = SyncJson.encodeToString(PushRequest.serializer(), pushRequest)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN decoding push request EXPECT reference object`() {
        // Prepare
        val expected = pushRequest

        // Do
        val actual = SyncJson.decodeFromString(PushRequest.serializer(), PUSH_JSON)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN encoding pull response EXPECT reference json`() {
        // Prepare
        val expected = PULL_JSON

        // Do
        val actual = SyncJson.encodeToString(PullResponse.serializer(), pullResponse)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN decoding pull response EXPECT reference object`() {
        // Prepare
        val expected = pullResponse

        // Do
        val actual = SyncJson.decodeFromString(PullResponse.serializer(), PULL_JSON)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN encoding session response EXPECT reference json`() {
        // Prepare
        val expected = SESSION_JSON

        // Do
        val actual = SyncJson.encodeToString(SessionResponse.serializer(), session)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN decoding session response EXPECT reference object`() {
        // Prepare
        val expected = session

        // Do
        val actual = SyncJson.decodeFromString(SessionResponse.serializer(), SESSION_JSON)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN encoding rates response EXPECT reference json`() {
        // Prepare
        val expected = RATES_JSON

        // Do
        val actual = SyncJson.encodeToString(RatesResponse.serializer(), rates)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN decoding rates response EXPECT reference object`() {
        // Prepare
        val expected = rates

        // Do
        val actual = SyncJson.decodeFromString(RatesResponse.serializer(), RATES_JSON)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN encoding api error EXPECT reference json`() {
        // Prepare
        val expected = ERROR_JSON

        // Do
        val actual = SyncJson.encodeToString(ApiError.serializer(), apiError)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN decoding api error EXPECT reference object`() {
        // Prepare
        val expected = apiError

        // Do
        val actual = SyncJson.decodeFromString(ApiError.serializer(), ERROR_JSON)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field value is null EXPECT null kept after round trip`() {
        // Prepare
        val expected = FieldValue(JsonNull, stamp)

        // Do
        val actual = SyncJson.decodeFromString(
            FieldValue.serializer(),
            SyncJson.encodeToString(FieldValue.serializer(), expected),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN response has an unknown key EXPECT it is ignored`() {
        // Prepare
        val expected = ApiError("x")

        // Do
        val actual = SyncJson.decodeFromString(ApiError.serializer(), """{"error":"x","extra":1}""")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pull response has a record of an unknown type EXPECT it skipped`() {
        // Prepare
        val json = """{"records":[{"type":"FUTURE_THING","id":"x","fields":{}},$RECORD_JSON,"revision":7}],"after":8,"hasMore":false,"serverTime":5000}"""
        val expected = PullResponse(listOf(record.copy(revision = 7)), after = 8, hasMore = false, serverTime = 5_000)

        // Do
        val actual = SyncJson.decodeFromString(PullResponse.serializer(), json)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app 0_5_4 reads a pull with goal records EXPECT goals skipped and the rest kept`() {
        // Prepare
        val known054 = EntityType.entries.map { it.name }.toSet() - setOf("SAVINGS_GOAL", "GOAL_MOVE")
        val goal = record.copy(
            type = EntityType.SAVINGS_GOAL, id = "00000000-0000-0000-0000-000000000002", revision = 8,
            fields = mapOf("name" to FieldValue(JsonPrimitive("Отпуск"), stamp), "targetAmount" to FieldValue(JsonPrimitive(1_000), stamp)),
        )
        val move = record.copy(
            type = EntityType.GOAL_MOVE, id = "00000000-0000-0000-0000-000000000003", revision = 9,
            fields = mapOf("goalId" to FieldValue(JsonPrimitive(goal.id), stamp), "amount" to FieldValue(JsonPrimitive(500), stamp)),
        )
        val json = SyncJson.encodeToString(
            PullResponse.serializer(), PullResponse(listOf(goal, record.copy(revision = 7), move), after = 9, hasMore = false, serverTime = 5_000),
        )
        val records = SyncJson.parseToJsonElement(json).jsonObject.getValue("records")
        val expected = listOf(record.copy(revision = 7))

        // Do
        val actual = SyncJson.decodeFromJsonElement(KnownTypesSerializer(known054), records)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN session has an unknown role EXPECT UNKNOWN instead of a failure`() {
        // Prepare
        val json = SESSION_JSON.replace("OWNER", "AUDITOR")
        val expected = session.copy(role = Role.UNKNOWN)

        // Do
        val actual = SyncJson.decodeFromString(SessionResponse.serializer(), json)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates have an unknown source EXPECT UNKNOWN instead of a failure`() {
        // Prepare
        val json = RATES_JSON.replace("\"CBA\"", "\"ECB\"")
        val expected = OfficialRateSource.UNKNOWN

        // Do
        val actual = SyncJson.decodeFromString(RatesResponse.serializer(), json).official.single().source

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN push response has an unknown reject reason EXPECT UNKNOWN instead of a failure`() {
        // Prepare
        val json = """{"accepted":0,"unchanged":0,"clamped":0,"rejected":[{"type":"PAYEE","id":"x","reason":"TOO_FUNNY"}],"revision":1,"serverTime":5}"""
        val expected = RejectReason.UNKNOWN

        // Do
        val actual = SyncJson.decodeFromString(PushResponse.serializer(), json).rejected.single().reason

        // Check
        assertEquals(expected, actual)
    }
}
