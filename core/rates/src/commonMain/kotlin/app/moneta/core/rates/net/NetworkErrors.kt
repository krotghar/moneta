package app.moneta.core.rates.net

import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import kotlinx.io.IOException

/**
 * The browser engine fails with a JS error, a [Throwable] that is neither an [Exception] nor an [Error], which the
 * `catch (e: Exception)` of the callers misses. It becomes an [IOException], as a network failure on the JVM is.
 */
val NetworkErrors = createClientPlugin("NetworkErrors") {
    on(Send) { request ->
        try {
            proceed(request)
        } catch (e: Exception) {
            throw e
        } catch (e: Error) {
            throw e
        } catch (e: Throwable) {
            throw IOException("Network request failed: ${e.message}", e)
        }
    }
}
