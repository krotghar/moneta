package app.moneta.sync.client

import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.api.syncHttpClient
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.call
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.toByteArray
import kotlinx.serialization.json.JsonPrimitive
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A server that is slow to answer (longer than the default 10 s socket timeout of OkHttp) must not look like a lost connection. */
class SyncHttpClientTest {
    private val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    private val http = syncHttpClient()

    @AfterTest
    fun tearDown() {
        http.close()
        socket.close()
    }

    @Test
    fun `WHEN server answers after eleven seconds EXPECT response received`() = runBlocking {
        // Prepare
        val body = """{"records":[],"after":0,"hasMore":false,"serverTime":0}"""
        thread(isDaemon = true) {
            runCatching {
                socket.accept().use { client ->
                    val input = client.getInputStream()
                    val buffer = ByteArray(8192)
                    input.read(buffer)
                    Thread.sleep(11_000)
                    val answer = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                    client.getOutputStream().apply {
                        write(answer.toByteArray())
                        flush()
                    }
                }
            }
        }
        val expected = PullResponse(records = emptyList(), after = 0, hasMore = false, serverTime = 0)

        // Do
        val actual = KtorSyncApi(http).pull("http://127.0.0.1:${socket.localPort}", "t", 0, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pushing through the sync client EXPECT the body sent gzip compressed`() = runBlocking {
        // Prepare
        var encoding: String? = null
        var raw = ByteArray(0)
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            routing {
                post(SyncPaths.PUSH) {
                    encoding = call.request.headers[HttpHeaders.ContentEncoding]
                    raw = call.receiveChannel().toByteArray()
                    call.respondText(
                        SyncJson.encodeToString(PushResponse.serializer(), PushResponse(3, 0, 0, emptyList(), 3, 0)),
                        ContentType.Application.Json,
                    )
                }
            }
        }.start(wait = false)
        val request = PushRequest(
            (1..3).map { n ->
                SyncRecord(EntityType.PAYEE, "00000000-0000-0000-0000-00000000000$n", mapOf("name" to FieldValue(JsonPrimitive("Payee $n"), Hlc(1_000, 0, "dev"))), 10, "author")
            },
        )
        val expected = "gzip" to SyncJson.encodeToString(PushRequest.serializer(), request)

        // Do
        try {
            KtorSyncApi(http).push("http://127.0.0.1:${server.engine.resolvedConnectors().first().port}", "t", request)
        } finally {
            server.stop(100, 1_000)
        }
        val actual = encoding to GZIPInputStream(raw.inputStream()).use { String(it.readBytes()) }

        // Check
        assertEquals(expected, actual)
    }
}
