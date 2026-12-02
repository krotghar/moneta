package app.moneta.server

import app.moneta.server.auth.TokenHasher
import app.moneta.server.db.query
import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.test.Test
import kotlin.test.assertEquals

private val ownerMemberId = "00000000-0000-0000-0000-0000000000aa"

class AuthRoutesTest {

    @Test
    fun `WHEN creating a family without secret header EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.FAMILIES) {
            contentType(ContentType.Application.Json)
            setBody("""{"familyName":"F","memberName":"M","deviceName":"D"}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN creating a family with a wrong secret EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.FAMILIES) {
            header(SyncHeaders.BOOTSTRAP_SECRET, "not-the-secret")
            contentType(ContentType.Application.Json)
            setBody("""{"familyName":"F","memberName":"M","deviceName":"D"}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN bootstrap secret is not configured EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture(bootstrapSecret = "")
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.FAMILIES) {
            contentType(ContentType.Application.Json)
            setBody("""{"familyName":"F","memberName":"M","deviceName":"D"}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN creating a family with the right secret EXPECT the returned token works`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val session = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = client.get(SyncPaths.FAMILY) { bearer(session.token) }.status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }

    @Test
    fun `WHEN creating a family with memberId EXPECT the owner has that id`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.createFamily(fixture.bootstrapSecret, memberId = ownerMemberId).memberId

        // Check
        assertEquals(ownerMemberId, actual)
    }

    @Test
    fun `WHEN memberId is already taken EXPECT a new member id`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        client.createFamily(fixture.bootstrapSecret, memberId = ownerMemberId)

        // Do
        val actual = client.createFamily(fixture.bootstrapSecret, memberId = ownerMemberId).memberId

        // Check
        assertEquals(false, actual == ownerMemberId)
    }

    @Test
    fun `WHEN a member creates an invite EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)

        // Do
        val actual = client.post(SyncPaths.INVITES) { bearer(member.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN joining by an owner invite code EXPECT a new member with MEMBER role`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val invite = client.createInvite(owner.token)

        // Do
        val member = client.joinFamily(invite.code, memberName = "Anna")
        val family: FamilyResponse = client.get(SyncPaths.FAMILY) { bearer(member.token) }.body()
        val actual = family.members.map { it.name to it.role }.toSet()

        // Check
        assertEquals(setOf("Owner" to Role.OWNER, "Anna" to Role.MEMBER), actual)
    }

    @Test
    fun `WHEN the invite code is typed in lower case without dash EXPECT join succeeds`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val code = client.createInvite(owner.token).code.replace("-", "").lowercase()

        // Do
        val actual = client.joinFamily(code).role

        // Check
        assertEquals(Role.MEMBER, actual)
    }

    @Test
    fun `WHEN joining twice with the same code EXPECT 400 invite_invalid`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val code = client.createInvite(owner.token).code
        client.joinFamily(code)
        val expected = ApiError(ApiErrors.INVITE_INVALID)

        // Do
        val response = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$code","memberName":"M","deviceName":"D"}""")
        }
        val actual = response.body<ApiError>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the invite expired EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val code = client.createInvite(owner.token).code
        fixture.clock.millis += 25 * 3_600_000L

        // Do
        val actual = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$code","memberName":"M","deviceName":"D"}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN the code is unknown EXPECT the same body as for a used code`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val code = client.createInvite(owner.token).code
        client.joinFamily(code)
        val used = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$code","memberName":"M","deviceName":"D"}""")
        }.bodyAsText()

        // Do
        val actual = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"ZZZZ-ZZZZ","memberName":"M","deviceName":"D"}""")
        }.bodyAsText()

        // Check
        assertEquals(used, actual)
    }

    @Test
    fun `WHEN the owner revokes a member device EXPECT its token gets 401 device_revoked`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }
        val expected = ApiError(ApiErrors.DEVICE_REVOKED)

        // Do
        val response = client.get(SyncPaths.FAMILY) { bearer(member.token) }
        val actual = response.body<ApiError>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a member revokes another device EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)

        // Do
        val actual = client.delete(SyncPaths.device(owner.deviceId)) { bearer(member.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a member revokes its own device EXPECT 204`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)

        // Do
        val actual = client.delete(SyncPaths.device(member.deviceId)) { bearer(member.token) }.status

        // Check
        assertEquals(HttpStatusCode.NoContent, actual)
    }

    @Test
    fun `WHEN revoking a device of another family EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val stranger = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = client.delete(SyncPaths.device(stranger.deviceId)) { bearer(owner.token) }.status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN the owner revokes the last owner device EXPECT 409`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = client.delete(SyncPaths.device(owner.deviceId)) { bearer(owner.token) }.status

        // Check
        assertEquals(HttpStatusCode.Conflict, actual)
    }

    @Test
    fun `WHEN the token is unknown EXPECT 401 unauthorized`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val expected = ApiError(ApiErrors.UNAUTHORIZED)

        // Do
        val actual = client.get(SyncPaths.FAMILY) { bearer("mt_unknown") }.body<ApiError>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is stored EXPECT only the token hash in the database`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val session = client.createFamily(fixture.bootstrapSecret)
        val expected = TokenHasher.hash(session.token).toList()

        // Do
        val actual = fixture.db.tx { c ->
            c.query("select token_hash from device where id = ?", UUID.fromString(session.deviceId)) { it.getBytes(1).toList() }.single()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recovering the owner without configured secret EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture(bootstrapSecret = "")
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.ownerInvites(UUID.randomUUID().toString())).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN recovering the owner with a wrong secret EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = client.post(SyncPaths.ownerInvites(owner.familyId)) {
            header(SyncHeaders.BOOTSTRAP_SECRET, "not-the-secret")
        }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN joining by an owner recovery invite EXPECT a new device of the existing owner`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val invite = client.post(SyncPaths.ownerInvites(owner.familyId)) {
            header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret)
        }.body<app.moneta.sync.protocol.api.CreateInviteResponse>()

        // Do
        val recovered = client.joinFamily(invite.code)
        val actual = Triple(recovered.memberId, recovered.role, recovered.deviceId != owner.deviceId)

        // Check
        assertEquals(Triple(owner.memberId, Role.OWNER, true), actual)
    }

    @Test
    fun `WHEN auth requests exceed the limit EXPECT 429`() = testApplication {
        // Prepare
        val fixture = ServerFixture(rateLimitPerMinute = 3)
        application { module(fixture.deps) }
        val client = jsonClient()
        repeat(3) {
            client.post(SyncPaths.JOIN) {
                contentType(ContentType.Application.Json)
                setBody("""{"code":"AAAA-AAAA","memberName":"M","deviceName":"D"}""")
            }
        }

        // Do
        val actual = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"AAAA-AAAA","memberName":"M","deviceName":"D"}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.TooManyRequests, actual)
    }

    @Test
    fun `WHEN the body is not valid json EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("{not json")
        }.status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN the limit is exceeded EXPECT the rate_limited error body`() = testApplication {
        // Prepare
        val fixture = ServerFixture(rateLimitPerMinute = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"AAAA-AAAA","memberName":"M","deviceName":"D"}""")
        }
        val expected = ApiError(ApiErrors.RATE_LIMITED)

        // Do
        val actual = client.post(SyncPaths.JOIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"AAAA-AAAA","memberName":"M","deviceName":"D"}""")
        }.body<ApiError>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an invite is stored EXPECT only the hash of its normalized code in the database`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val invite = client.createInvite(owner.token)
        val expected = TokenHasher.hash(app.moneta.server.auth.TokenGenerator.normalizeCode(invite.code)).toList()

        // Do
        val actual = fixture.db.tx { c ->
            c.query("select code_hash from invite where id = ?", UUID.fromString(invite.inviteId)) { it.getBytes(1).toList() }.single()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two owner devices are revoked at once EXPECT the family keeps an active owner device`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val first = client.createFamily(fixture.bootstrapSecret)
        val recoveryCode = client.post(SyncPaths.ownerInvites(first.familyId)) {
            header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret)
        }.body<app.moneta.sync.protocol.api.CreateInviteResponse>().code
        val second = client.joinFamily(recoveryCode)

        // Do
        val statuses = coroutineScope {
            listOf(first to second, second to first).map { (caller, target) ->
                async { client.delete(SyncPaths.device(target.deviceId)) { bearer(caller.token) }.status }
            }.map { it.await() }
        }

        // Check
        assertEquals(1, statuses.count { it == HttpStatusCode.NoContent })
    }
}
