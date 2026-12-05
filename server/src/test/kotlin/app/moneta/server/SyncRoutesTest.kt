package app.moneta.server

import app.moneta.server.db.query
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

private val stamp = Hlc(1_000, 0, "devA")
private val laterStamp = Hlc(2_000, 0, "devA")

private fun payeeId(n: Int): String = UUID(0, n.toLong()).toString()

private fun payee(n: Int, name: String = "Payee $n", t: Hlc = stamp) = SyncRecord(
    EntityType.PAYEE, payeeId(n), mapOf("name" to FieldValue(JsonPrimitive(name), t)), createdAt = 10, authorId = "author",
)

private val oldFormatAccountFields = mapOf(
    "name" to FieldValue(JsonPrimitive("Card"), stamp),
    "type" to FieldValue(JsonPrimitive("CARD"), stamp),
    "currency" to FieldValue(JsonPrimitive("AMD"), stamp),
    "inBudget" to FieldValue(JsonPrimitive(true), stamp),
    "startBalance" to FieldValue(JsonPrimitive(0L), stamp),
    "startDate" to FieldValue(JsonPrimitive("2030-05-17"), stamp),
    "termsInterestRate" to FieldValue(JsonNull, stamp),
    "termsStartDate" to FieldValue(JsonNull, stamp),
    "termsPeriodCount" to FieldValue(JsonNull, stamp),
    "termsPeriodUnit" to FieldValue(JsonNull, stamp),
    "termsCapitalization" to FieldValue(JsonNull, stamp),
    "termsPayoffStep" to FieldValue(JsonNull, stamp),
    "termsPayoffUnit" to FieldValue(JsonNull, stamp),
)
private val planningFields = mapOf(
    "goalAmount" to FieldValue(JsonPrimitive(900_000L), stamp),
    "goalDate" to FieldValue(JsonPrimitive("2030-12-01"), stamp),
    "loanAmount" to FieldValue(JsonPrimitive(5_000_000L), stamp),
    "loanPaymentKind" to FieldValue(JsonPrimitive("ANNUITY"), stamp),
    "loanPayment" to FieldValue(JsonNull, stamp),
)

private suspend fun HttpClient.push(token: String, vararg records: SyncRecord) = post(SyncPaths.PUSH) {
    bearer(token)
    contentType(ContentType.Application.Json)
    setBody(PushRequest(records.toList()))
}

private suspend fun HttpClient.pull(token: String, query: String = ""): PullResponse =
    get(SyncPaths.PULL + query) { bearer(token) }.body()

private fun gzip(bytes: ByteArray, times: Int = 1): ByteArray =
    (1..times).fold(bytes) { acc, _ ->
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(acc) } }.toByteArray()
    }

private suspend fun HttpClient.pushRaw(token: String, body: ByteArray, encoding: String) = post(SyncPaths.PUSH) {
    bearer(token)
    contentType(ContentType.Application.Json)
    header(HttpHeaders.ContentEncoding, encoding)
    setBody(body)
}

class SyncRoutesTest {

    @Test
    fun `WHEN pushing a record EXPECT pull returns it with revision 1`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1))
        val expected = listOf(payee(1).copy(revision = 1))

        // Do
        val actual = client.pull(owner.token).records

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pushing the same batch twice EXPECT unchanged and revision stays`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1), payee(2))
        val expected = Triple(0, 2, 2L)

        // Do
        val second = client.push(owner.token, payee(1), payee(2)).body<PushResponse>()
        val actual = Triple(second.accepted, second.unchanged, second.revision)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pushing a later edit EXPECT revision grows and pull shows the new value`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1))
        client.push(owner.token, payee(1, name = "Renamed", t = laterStamp).copy(createdAt = null, authorId = null))
        val expected = listOf(FieldValue(JsonPrimitive("Renamed"), laterStamp) to 2L)

        // Do
        val actual = client.pull(owner.token).records.map { it.fields.getValue("name") to it.revision }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pulling in pages EXPECT limit hasMore and cursor`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, *(1..5).map { payee(it) }.toTypedArray())

        // Do
        val first = client.pull(owner.token, "?limit=2")
        val second = client.pull(owner.token, "?after=${first.after}&limit=2")
        val third = client.pull(owner.token, "?after=${second.after}&limit=2")
        val actual = listOf(first.hasMore to first.after, second.hasMore to second.after, third.hasMore to third.after)

        // Check
        assertEquals(listOf(true to 2L, true to 4L, false to 5L), actual)
    }

    @Test
    fun `WHEN pulling past the end EXPECT empty page with the same cursor`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1))

        // Do
        val page = client.pull(owner.token, "?after=1")
        val actual = Triple(page.records, page.after, page.hasMore)

        // Check
        assertEquals(Triple(emptyList(), 1L, false), actual)
    }

    @Test
    fun `WHEN pushing more than 500 records EXPECT 413`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = client.push(owner.token, *(1..501).map { payee(it) }.toTypedArray()).status

        // Check
        assertEquals(HttpStatusCode.PayloadTooLarge, actual)
    }

    @Test
    fun `WHEN a push body is gzip compressed EXPECT the record stored and pulled`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val body = gzip(SyncJson.encodeToString(PushRequest.serializer(), PushRequest(listOf(payee(1)))).toByteArray())
        val expected = listOf(payee(1).copy(revision = 1))

        // Do
        client.pushRaw(owner.token, body, "gzip")
        val actual = client.pull(owner.token).records

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a gzip push unpacks beyond the body limit EXPECT 413`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val json = """{"records":[]""" + " ".repeat(9 * 1024 * 1024) + "}"
        val expected = HttpStatusCode.PayloadTooLarge to ApiError(ApiErrors.BATCH_TOO_LARGE)

        // Do
        val response = client.pushRaw(owner.token, gzip(json.toByteArray()), "gzip")
        val actual = response.status to response.body<ApiError>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a push declares a chain of encodings EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val body = gzip("""{"records":[]}""".toByteArray(), times = 2)

        // Do
        val actual = client.pushRaw(owner.token, body, "gzip, gzip").status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN a batch has invalid records EXPECT them rejected and the rest accepted`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val unknownField = payee(2).copy(fields = mapOf("nickname" to FieldValue(JsonPrimitive("x"), stamp)))
        val notManual = SyncRecord(
            EntityType.EXCHANGE_RATE, "2030-05-17|USD|AMD", mapOf("source" to FieldValue(JsonPrimitive("CBA"), stamp)), 10, "author",
        )
        val badSetting = SyncRecord(
            EntityType.SETTING, "last_import_at", mapOf("value" to FieldValue(JsonPrimitive("x"), stamp)), 10, "author",
        )
        val expected = Triple(
            1,
            listOf(RejectReason.UNKNOWN_FIELD, RejectReason.NOT_SYNCED, RejectReason.NOT_SYNCED),
            1,
        )

        // Do
        val response = client.push(owner.token, payee(1), unknownField, notManual, badSetting).body<PushResponse>()
        val actual = Triple(response.accepted, response.rejected.map { it.reason }, client.pull(owner.token).records.size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new record has no createdAt EXPECT MISSING_META`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val expected = listOf(RejectReason.MISSING_META)

        // Do
        val response = client.push(owner.token, payee(1).copy(createdAt = null)).body<PushResponse>()
        val actual = response.rejected.map { it.reason }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a stamp is far in the future EXPECT it clamped to server time`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val future = Hlc(fixture.clock.millis + 3_600_000, 3, "devA")
        val expected = Triple(1, Hlc(fixture.clock.millis, 3, "devA"), 1)

        // Do
        val response = client.push(owner.token, payee(1, t = future)).body<PushResponse>()
        val stored = client.pull(owner.token).records.single().fields.getValue("name").t
        val actual = Triple(response.clamped, stored, response.accepted)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another family pulls EXPECT it sees nothing`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val stranger = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1))

        // Do
        val actual = client.pull(stranger.token).records

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN pushing without a token EXPECT 401`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.PUSH) {
            contentType(ContentType.Application.Json)
            setBody("""{"records":[]}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN a change is accepted EXPECT it is logged with the changed fields only`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1))
        client.push(owner.token, payee(1, name = "Renamed", t = laterStamp).copy(createdAt = null, authorId = null))
        val expected = listOf(2L to """["name"]""")

        // Do
        val actual = fixture.db.tx { c ->
            c.query("select revision, (select jsonb_agg(k) from jsonb_object_keys(fields) k)::text from sync_change where revision = 2") {
                it.getLong(1) to it.getString(2)
            }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a field value is null EXPECT null kept through push and pull`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val record = payee(1).copy(fields = payee(1).fields + ("deletedAt" to FieldValue(JsonNull, stamp)))
        client.push(owner.token, record)
        val expected = FieldValue(JsonNull, stamp)

        // Do
        val actual = client.pull(owner.token).records.single().fields.getValue("deletedAt")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new record has an inconsistent recurrence rule EXPECT it rejected and not stored`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val form = mapOf(
            "kind" to FieldValue(JsonPrimitive("EXPENSE"), stamp),
            "outcomeAccountId" to FieldValue(JsonPrimitive(payeeId(20)), stamp),
            "outcomeAmount" to FieldValue(JsonPrimitive(100L), stamp),
            "incomeAccountId" to FieldValue(JsonNull, stamp),
            "incomeAmount" to FieldValue(JsonNull, stamp),
            "categoryId" to FieldValue(JsonNull, stamp),
            "payeeId" to FieldValue(JsonNull, stamp),
        )
        val rule = mapOf(
            "startDate" to FieldValue(JsonPrimitive("2030-05-17"), stamp),
            "endDate" to FieldValue(JsonPrimitive("2030-06-17"), stamp),
            "intervalUnit" to FieldValue(JsonPrimitive("MONTH"), stamp),
            "intervalStep" to FieldValue(JsonPrimitive(1), stamp),
            "weekdays" to FieldValue(JsonNull, stamp),
            "monthDay" to FieldValue(JsonNull, stamp),
            "occurrenceCount" to FieldValue(JsonNull, stamp),
        )
        val broken = SyncRecord(
            EntityType.RECURRING_OPERATION, payeeId(7), form + rule + ("occurrenceCount" to FieldValue(JsonPrimitive(3), stamp)),
            createdAt = 10, authorId = "author",
        )
        val valid = broken.copy(id = payeeId(6), fields = form + rule)

        // Do
        val response = client.push(owner.token, broken, valid).body<PushResponse>()
        val actual = Triple(response.rejected.map { it.id to it.reason }, response.accepted, client.pull(owner.token).records.map { it.id })

        // Check
        assertEquals(Triple(listOf(payeeId(7) to RejectReason.INVALID_VALUE), 1, listOf(payeeId(6))), actual)
    }

    @Test
    fun `WHEN a clamped batch is repeated after a later edit by another device EXPECT the later edit kept`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val now = fixture.clock.millis
        val future = payee(1, name = "from clock ahead", t = Hlc(now + 3_600_000, 0, "devA"))
        val later = payee(1, name = "later edit", t = Hlc(now + 5_000, 0, "devB")).copy(createdAt = null, authorId = null)
        client.push(owner.token, future)
        client.push(owner.token, later)
        fixture.clock.millis = now + 20_000
        val expected = Triple(FieldValue(JsonPrimitive("later edit"), Hlc(now + 5_000, 0, "devB")), 0, 2L)

        // Do
        val repeat = client.push(owner.token, future).body<PushResponse>()
        val stored = client.pull(owner.token).records.single()
        val actual = Triple(stored.fields.getValue("name"), repeat.accepted, stored.revision)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a clamped batch is repeated unchanged EXPECT unchanged and the revision stays`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val future = payee(1, t = Hlc(fixture.clock.millis + 3_600_000, 0, "devA"))
        client.push(owner.token, future)
        fixture.clock.millis += 20_000
        val expected = Triple(0, 1, 1L)

        // Do
        val repeat = client.push(owner.token, future).body<PushResponse>()
        val actual = Triple(repeat.accepted, repeat.unchanged, repeat.revision)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN many devices push at once EXPECT revisions without gaps or duplicates`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val expected = (1L..8L).toList()

        // Do
        val responses = coroutineScope { (1..8).map { n -> async { client.push(owner.token, payee(n)).body<PushResponse>() } }.awaitAll() }
        val actual = client.pull(owner.token).records.map { it.revision }

        // Check
        assertEquals(expected, actual)
        assertEquals(8, responses.sumOf { it.accepted })
    }

    @Test
    fun `WHEN a revoked device pushes EXPECT 401 device_revoked`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }
        val expected = ApiError(ApiErrors.DEVICE_REVOKED)

        // Do
        val response = client.push(member.token, payee(1))
        val actual = response.body<ApiError>()

        // Check
        assertEquals(expected, actual)
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `WHEN a revoked device pulls EXPECT 401 device_revoked`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }
        val expected = ApiError(ApiErrors.DEVICE_REVOKED)

        // Do
        val actual = client.get(SyncPaths.PULL) { bearer(member.token) }.body<ApiError>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation lacks required fields EXPECT it rejected`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val operation = SyncRecord(
            EntityType.OPERATION, payeeId(8), mapOf("comment" to FieldValue(JsonPrimitive("x"), stamp)), createdAt = 10, authorId = "author",
        )

        // Do
        val actual = client.push(owner.token, operation).body<PushResponse>().rejected.map { it.reason }

        // Check
        assertEquals(listOf(RejectReason.INVALID_VALUE), actual)
    }

    @Test
    fun `WHEN debts with a category are pushed EXPECT the given one accepted and the received one rejected`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val common = mapOf(
            "kind" to FieldValue(JsonPrimitive("DEBT"), stamp),
            "categoryId" to FieldValue(JsonPrimitive(payeeId(21)), stamp),
            "payeeId" to FieldValue(JsonPrimitive(payeeId(22)), stamp),
            "date" to FieldValue(JsonPrimitive("2030-05-17"), stamp),
            "originalAmount" to FieldValue(JsonNull, stamp),
            "originalCurrency" to FieldValue(JsonNull, stamp),
            "conversionSource" to FieldValue(JsonNull, stamp),
        )
        val given = SyncRecord(
            EntityType.OPERATION, payeeId(23),
            common + mapOf(
                "outcomeAccountId" to FieldValue(JsonPrimitive(payeeId(20)), stamp),
                "outcomeAmount" to FieldValue(JsonPrimitive(100L), stamp),
                "incomeAccountId" to FieldValue(JsonNull, stamp),
                "incomeAmount" to FieldValue(JsonNull, stamp),
            ),
            createdAt = 10, authorId = "author",
        )
        val received = given.copy(
            id = payeeId(24),
            fields = common + mapOf(
                "outcomeAccountId" to FieldValue(JsonNull, stamp),
                "outcomeAmount" to FieldValue(JsonNull, stamp),
                "incomeAccountId" to FieldValue(JsonPrimitive(payeeId(20)), stamp),
                "incomeAmount" to FieldValue(JsonPrimitive(100L), stamp),
            ),
        )
        val expected = Triple(1, listOf(payeeId(24)), listOf(RejectReason.INVALID_VALUE))

        // Do
        val response = client.push(owner.token, given, received).body<PushResponse>()
        val actual = Triple(response.accepted, response.rejected.map { it.id }, response.rejected.map { it.reason })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an allocation field does not match its key EXPECT INVALID_ID`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val allocation = SyncRecord(
            EntityType.BUDGET_ALLOCATION, "${payeeId(9)}|2030-05",
            mapOf(
                "categoryId" to FieldValue(JsonPrimitive(payeeId(10)), stamp),
                "month" to FieldValue(JsonPrimitive("2030-05"), stamp),
                "amount" to FieldValue(JsonPrimitive(100L), stamp),
                "currency" to FieldValue(JsonPrimitive("AMD"), stamp),
            ),
            createdAt = 10, authorId = "author",
        )

        // Do
        val actual = client.push(owner.token, allocation).body<PushResponse>().rejected.map { it.reason }

        // Check
        assertEquals(listOf(RejectReason.INVALID_ID), actual)
    }

    @Test
    fun `WHEN the client asks for another protocol version EXPECT 426`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = client.get(SyncPaths.PULL) {
            bearer(owner.token)
            header(SyncHeaders.PROTOCOL_VERSION, "2")
        }.status

        // Check
        assertEquals(HttpStatusCode.UpgradeRequired, actual)
    }

    @Test
    fun `WHEN any request is answered EXPECT the server protocol version header`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.get(SyncPaths.HEALTH).headers[SyncHeaders.PROTOCOL_VERSION]

        // Check
        assertEquals("1", actual)
    }

    @Test
    fun `WHEN one field of a clamped group is edited later EXPECT the edit applied and the clamped field kept`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val now = fixture.clock.millis
        val ahead = Hlc(now + 3_600_000, 0, "devA")
        val created = payee(1).copy(
            fields = mapOf(
                "name" to FieldValue(JsonPrimitive("Cafe"), ahead),
                "externalSource" to FieldValue(JsonPrimitive("ZENMONEY"), ahead),
                "externalId" to FieldValue(JsonPrimitive("old"), ahead),
            ),
        )
        client.push(owner.token, created)
        fixture.clock.millis = now + 20_000
        val edit = created.copy(
            fields = created.fields + ("externalId" to FieldValue(JsonPrimitive("new"), Hlc(now + 3_600_001, 1, "devA"))),
        )
        val expected = listOf(JsonPrimitive("Cafe"), JsonPrimitive("ZENMONEY"), JsonPrimitive("new"))

        // Do
        val response = client.push(owner.token, edit).body<PushResponse>()
        val stored = client.pull(owner.token).records.single().fields
        val actual = listOf(stored.getValue("name").v, stored.getValue("externalSource").v, stored.getValue("externalId").v)

        // Check
        assertEquals(expected, actual)
        assertEquals(1, response.accepted)
    }

    @Test
    fun `WHEN a clamped batch is repeated after the clock caught up EXPECT another device edit kept`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val now = fixture.clock.millis
        val future = payee(1, name = "from clock ahead", t = Hlc(now + 3_600_000, 0, "devA"))
        val later = payee(1, name = "later edit", t = Hlc(now + 5_000, 0, "devB")).copy(createdAt = null, authorId = null)
        client.push(owner.token, future)
        client.push(owner.token, later)
        fixture.clock.millis = now + 2 * 3_600_000L
        val expected = JsonPrimitive("later edit")

        // Do
        client.push(owner.token, future)
        val actual = client.pull(owner.token).records.single().fields.getValue("name").v

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clamped rows are older than 30 days EXPECT the next push removes them`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.push(owner.token, payee(1, t = Hlc(fixture.clock.millis + 3_600_000, 0, "devA")))
        fixture.clock.millis += 31L * 24 * 3_600_000
        val expected = 0L

        // Do
        client.push(owner.token, payee(2, t = Hlc(fixture.clock.millis, 0, "devA")))
        val actual = fixture.db.tx { c -> c.query("select count(*) from sync_clamped") { it.getLong(1) }.single() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a clamped operation form is edited by another device and then by the first one EXPECT both edits kept`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val now = fixture.clock.millis
        val ahead = Hlc(now + 3_600_000, 0, "devA")
        fun form(t: Hlc, amount: Long, category: String?) = mapOf(
            "kind" to FieldValue(JsonPrimitive("EXPENSE"), t),
            "outcomeAccountId" to FieldValue(JsonPrimitive(payeeId(20)), t),
            "outcomeAmount" to FieldValue(JsonPrimitive(amount), t),
            "incomeAccountId" to FieldValue(JsonNull, t),
            "incomeAmount" to FieldValue(JsonNull, t),
            "categoryId" to FieldValue(category?.let { JsonPrimitive(it) } ?: JsonNull, t),
            "payeeId" to FieldValue(JsonNull, t),
            "originalAmount" to FieldValue(JsonNull, t),
            "originalCurrency" to FieldValue(JsonNull, t),
            "conversionSource" to FieldValue(JsonNull, t),
        )
        val created = SyncRecord(
            EntityType.OPERATION, payeeId(30), form(ahead, 100, null) + ("date" to FieldValue(JsonPrimitive("2030-05-17"), ahead)),
            createdAt = 10, authorId = "author",
        )
        client.push(owner.token, created)
        val otherDeviceEdit = created.copy(
            fields = form(Hlc(now - 1_000, 0, "devB"), 100, null) + ("outcomeAmount" to FieldValue(JsonPrimitive(150L), Hlc(now + 5_000, 0, "devB"))),
            createdAt = null, authorId = null,
        )
        client.push(owner.token, otherDeviceEdit)
        fixture.clock.millis = now + 20_000
        val firstDeviceEdit = created.copy(
            fields = form(ahead, 100, null) + ("categoryId" to FieldValue(JsonPrimitive(payeeId(40)), Hlc(now + 3_600_001, 1, "devA"))),
            createdAt = null, authorId = null,
        )
        val expected = listOf(JsonPrimitive(payeeId(40)), JsonPrimitive(150L))

        // Do
        client.push(owner.token, firstDeviceEdit)
        val stored = client.pull(owner.token).records.single().fields
        val actual = listOf(stored.getValue("categoryId").v, stored.getValue("outcomeAmount").v)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account with goal and loan plan is pushed EXPECT it accepted and pulled with them`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val account = SyncRecord(EntityType.ACCOUNT, payeeId(30), oldFormatAccountFields + planningFields, createdAt = 10, authorId = "author")
        val expected = Pair(1, planningFields)

        // Do
        val accepted = client.push(owner.token, account).body<PushResponse>().accepted
        val actual = Pair(accepted, client.pull(owner.token).records.single().fields.filterKeys { it in planningFields })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account goal date comes without amount EXPECT INVALID_VALUE`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val broken = oldFormatAccountFields + mapOf(
            "goalAmount" to FieldValue(JsonNull, stamp), "goalDate" to FieldValue(JsonPrimitive("2030-12-01"), stamp),
        )
        val account = SyncRecord(EntityType.ACCOUNT, payeeId(31), broken, createdAt = 10, authorId = "author")
        val expected = listOf(RejectReason.INVALID_VALUE)

        // Do
        val actual = client.push(owner.token, account).body<PushResponse>().rejected.map { it.reason }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an old format account edits the name EXPECT it accepted and earlier goal kept in pull`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val id = payeeId(32)
        client.push(owner.token, SyncRecord(EntityType.ACCOUNT, id, oldFormatAccountFields + planningFields, createdAt = 10, authorId = "author"))
        val rename = SyncRecord(EntityType.ACCOUNT, id, mapOf("name" to FieldValue(JsonPrimitive("Renamed"), laterStamp)))
        val expected = Triple(1, JsonPrimitive("Renamed"), planningFields)

        // Do
        val accepted = client.push(owner.token, rename).body<PushResponse>().accepted
        val pulled = client.pull(owner.token).records.single().fields
        val actual = Triple(accepted, pulled.getValue("name").v, pulled.filterKeys { it in planningFields })

        // Check
        assertEquals(expected, actual)
    }
}
