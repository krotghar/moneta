package app.moneta.sync.client.web

import app.moneta.core.model.common.siteAddress
import app.moneta.core.model.common.webLoginLink
import app.moneta.sync.client.LandingSite
import kotlinx.coroutines.CancellationException

/**
 * What the QR on the page at [origin] says for a code: a link of the site next to it, which the app opens; a family's own
 * domain has no such site and gets the link of the app itself.
 */
class LoginLinks internal constructor(private val isLanding: suspend (String) -> Boolean) {
    internal constructor(landing: LandingSite) : this(landing::isAt)

    suspend fun at(origin: String): (code: String) -> String {
        val site = siteAddress(origin) ?: origin.takeIf { it.startsWith("https://") && foundLanding(it) }
        return { code -> webLoginLink(site, code) }
    }

    private suspend fun foundLanding(origin: String): Boolean = try {
        isLanding(origin)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}
