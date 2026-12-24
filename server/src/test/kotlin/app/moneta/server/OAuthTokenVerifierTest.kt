package app.moneta.server

import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.ConnectorTokenVerifier
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.db.query
import app.moneta.server.oauth.ConnectorTokenVerifierKey
import app.moneta.server.oauth.OAuthAddresses
import app.moneta.server.oauth.OAuthStore
import app.moneta.server.oauth.OAuthTokenVerifier
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DAY = 24L * 3_600_000

class OAuthTokenVerifierTest {

    private class Scene(
        val fixture: ServerFixture,
        val client: HttpClient,
        val verifier: ConnectorTokenVerifier,
        val owner: SessionResponse,
        val connection: Connection,
    ) {
        suspend fun aiDevice() =
            client.get(SyncPaths.FAMILY) { bearer(owner.token) }.body<FamilyResponse>().devices.single { it.kind == "ai" }
    }

    private fun connected(check: suspend Scene.() -> Unit) = testApplication {
        val fixture = ServerFixture(connectorUrl = CONNECTOR_URL)
        lateinit var verifier: ConnectorTokenVerifier
        application {
            module(fixture.deps)
            verifier = attributes[ConnectorTokenVerifierKey]
        }
        val client = oauthClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        Scene(fixture, client, verifier, owner, client.connectClaude(owner.token)).check()
    }

    @Test
    fun `WHEN the access token is alive EXPECT the member who approved it`() = connected {
        // Do
        val actual = verifier.verify(connection.tokens.access)

        // Check
        val expected =
            ConnectorPrincipal(UUID.fromString(owner.familyId), UUID.fromString(owner.memberId), UUID.fromString(aiDevice().id))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mcp needs the metadata address EXPECT it is built from the connector address`() = connected {
        // Do
        val actual = verifier.resourceMetadataUrl

        // Check
        val expected = "https://sync.example.com/.well-known/oauth-protected-resource/mcp"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the token is not an access token EXPECT null`() = connected {
        // Do
        val actual = listOf(connection.tokens.refresh, owner.token, "mca_unknown", "").map { verifier.verify(it) }

        // Check
        val expected = listOf<ConnectorPrincipal?>(null, null, null, null)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the access token is one millisecond from its end EXPECT it works and then dies`() = connected {
        // Do
        fixture.clock.millis += OAuthStore.ACCESS_TTL_MILLIS - 1
        val before = verifier.verify(connection.tokens.access) != null
        fixture.clock.millis += 1
        val actual = before to (verifier.verify(connection.tokens.access) != null)

        // Check
        val expected = true to false
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone revokes Claude EXPECT its access token dies at once`() = connected {
        // Prepare
        client.delete(SyncPaths.device(aiDevice().id)) { bearer(owner.token) }

        // Do
        val actual = verifier.verify(connection.tokens.access)

        // Check
        val expected: ConnectorPrincipal? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the token was issued for another resource EXPECT null`() = connected {
        // Prepare
        val other = OAuthTokenVerifier(fixture.db, fixture.clock, OAuthAddresses("https://other.example.com/mcp"))

        // Do
        val actual = other.verify(connection.tokens.access)

        // Check
        val expected: ConnectorPrincipal? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude was idle for the limit EXPECT the access token is refused and the device is revoked`() = connected {
        // Prepare
        fixture.db.tx { c -> c.query("update oauth_token set expires_at = 'infinity' returning 1") { 1 } }
        fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS

        // Do
        val principal = verifier.verify(connection.tokens.access)
        val revokedAt = fixture.db.tx { c -> c.query("select revoked_at from device where kind = 'ai'") { it.getTimestamp(1)?.time }.single() }
        val actual = principal to revokedAt

        // Check
        val expected = null to fixture.clock.millis
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude was idle a day less than the limit EXPECT the access token still works`() = connected {
        // Prepare
        fixture.db.tx { c -> c.query("update oauth_token set expires_at = 'infinity' returning 1") { 1 } }
        fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS - DAY

        // Do
        val actual = verifier.verify(connection.tokens.access) != null

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN tokens are used often EXPECT last seen moves in steps of a minute`() = connected {
        // Prepare
        val first = fixture.clock.millis
        verifier.verify(connection.tokens.access)

        // Do
        fixture.clock.millis += 59_999
        verifier.verify(connection.tokens.access)
        val within = aiDevice().lastSeenAt
        fixture.clock.millis += 1
        verifier.verify(connection.tokens.access)
        val actual = within to aiDevice().lastSeenAt

        // Check
        val expected = first to first + 60_000
        assertEquals(expected, actual)
    }
}
