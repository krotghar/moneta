package app.moneta.sync.client

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode

/**
 * Tells the landing site from a family's own server, which may stand on any domain and have no report form next to it:
 * only the landing serves the file that binds its domain to the app.
 */
internal class LandingSite(private val http: HttpClient) {
    private var known: Pair<String, Boolean>? = null

    suspend fun isAt(address: String): Boolean {
        known?.let { (site, landing) -> if (site == address) return landing }
        val response = http.get("${address.trimEnd('/')}/.well-known/assetlinks.json")
        val landing = response.status == HttpStatusCode.OK && "\"app.moneta\"" in response.bodyAsText()
        // An error of the server says nothing about the site: asked again next time.
        if (landing || response.status == HttpStatusCode.NotFound) known = address to landing
        return landing
    }
}
