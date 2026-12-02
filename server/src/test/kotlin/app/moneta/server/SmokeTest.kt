package app.moneta.server

import app.moneta.sync.protocol.api.SyncJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test

/** Запускается только задачей `:server:smokeTest` и только если задан `moneta.smoke.bootstrapSecret`. */
class SmokeTest {

    @Test
    fun `WHEN two devices edit offline against a live server EXPECT the S4 result`() = runBlocking {
        // Prepare
        val secret = System.getProperty("moneta.smoke.bootstrapSecret")
        assumeTrue(!secret.isNullOrEmpty(), "moneta.smoke.bootstrapSecret is not set")
        val base = System.getProperty("moneta.smoke.url") ?: "http://127.0.0.1:8080"
        val client = HttpClient(CIO) {
            install(ContentNegotiation) { json(SyncJson) }
            install(HttpTimeout) { requestTimeoutMillis = 60_000 }
            defaultRequest { url(base) }
        }

        // Do + Check
        client.use { TwoDevicesScenario(it, secret).run() }
    }
}
