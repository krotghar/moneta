package app.moneta.sync.client.api

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout

private const val REQUEST_TIMEOUT_MILLIS = 120_000L
private const val CONNECT_TIMEOUT_MILLIS = 15_000L
private const val SOCKET_TIMEOUT_MILLIS = 120_000L

fun syncHttpClient(): HttpClient = HttpClient {
    install(HttpTimeout) {
        requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
        connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS
        socketTimeoutMillis = SOCKET_TIMEOUT_MILLIS
    }
}
