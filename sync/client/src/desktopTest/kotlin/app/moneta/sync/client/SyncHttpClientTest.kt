package app.moneta.sync.client

import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.api.syncHttpClient
import app.moneta.sync.protocol.api.PullResponse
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
}
