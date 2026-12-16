package app.moneta.core.rates.net

import io.ktor.client.plugins.api.ClientPlugin
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import kotlinx.io.IOException

/**
 * The browser engine fails with an [Error] (`Fail to fetch`, a JS error inside), which the `catch (e: Exception)` of
 * the callers misses. On the web it becomes an [IOException], as a network failure on the JVM is; on the JVM an
 * [Error] stays fatal.
 */
val NetworkErrors: ClientPlugin<Unit> = networkErrors(Throwable::isFatalOnPlatform)

internal fun networkErrors(isFatal: (Throwable) -> Boolean): ClientPlugin<Unit> = createClientPlugin("NetworkErrors") {
    on(Send) { request ->
        try {
            proceed(request)
        } catch (e: Exception) {
            throw e
        } catch (e: Throwable) {
            if (isFatal(e)) throw e
            throw IOException("Network request failed: ${e.message}", e)
        }
    }
}

/** A failure that must not be turned into a network one: on the JVM an [Error]; in the browser nothing. */
internal expect fun Throwable.isFatalOnPlatform(): Boolean
