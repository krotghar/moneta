package app.moneta.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectorConfigTest {
    private val required = mapOf("MONETA_DB_URL" to "db", "MONETA_DB_USER" to "user", "MONETA_DB_PASSWORD" to "password")

    @Test
    fun connectorIsOffWithoutAddress() {
        val config = ServerConfig.fromEnv(required)

        assertFalse(config.connectorEnabled)
    }

    @Test
    fun connectorTakesItsPublicAddress() {
        val config = ServerConfig.fromEnv(required + ("MONETA_CONNECTOR_URL" to " https://sync.example.com/mcp "))

        assertTrue(config.connectorEnabled)
        assertEquals("https://sync.example.com/mcp", config.connectorUrl)
    }

    @Test
    fun plainHttpIsAllowedOnlyLocally() {
        assertEquals("http://localhost:8081/mcp", parseConnectorUrl("http://localhost:8081/mcp"))
        assertFailsWith<ConfigException> { parseConnectorUrl("http://sync.example.com/mcp") }
    }

    @Test
    fun wrongAddressStopsTheServer() {
        listOf("sync.example.com/mcp", "https://sync.example.com", "https://sync.example.com/mcp/", "https://sync.example.com/mcp?a=1", "https:///mcp")
            .forEach { assertFailsWith<ConfigException>(it) { parseConnectorUrl(it) } }
    }
}
