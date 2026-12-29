package app.moneta.sync.client

import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.issueFormAddress
import app.moneta.core.model.common.issueFormUrl
import app.moneta.core.model.common.landingFormAddress
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The form next to the sync server; in a family the link is signed by this device, otherwise the form asks for a code. */
class SyncProblemReports(
    private val engine: SyncEngine,
    /** The address of the form's server: the family one, otherwise ours; `null` — no form. */
    private val address: suspend () -> String?,
    private val version: AppVersion,
    private val linkTimeout: Duration = LINK_TIMEOUT,
    /** Whether the address is the landing site: the web version there talks to the server through the site's own address. */
    private val isLanding: suspend (String) -> Boolean = { false },
) : ProblemReports {

    override suspend fun isAvailable(): Boolean = base() != null

    override suspend fun formUrl(): String? {
        val base = base() ?: return null
        // Offline, slow or refused — the form still opens and offers a code or a sign-in.
        val token = withTimeoutOrNull(linkTimeout) { quietly { engine.reportLink()?.token } }
        return issueFormUrl(base, token, version.name())
    }

    override suspend fun identity(): String? = quietly { engine.reporterName() }

    override suspend fun approveSignIn(code: String): SignInResult {
        if (quietly { engine.isActive() } != true) return SignInResult.NotInFamily
        return try {
            if (engine.approveReportLogin(code)) SignInResult.Approved else SignInResult.NotFound
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncApiException) {
            when (e.status) {
                401 -> SignInResult.NotInFamily
                429 -> SignInResult.RateLimited
                else -> SignInResult.ServerError
            }
        } catch (_: Exception) {
            SignInResult.Offline
        }
    }

    private suspend fun base(): String? {
        val server = address() ?: return null
        return issueFormAddress(server)
            ?: landingFormAddress(server).takeIf { withTimeoutOrNull(linkTimeout) { quietly { isLanding(server) } } == true }
    }

    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        val LINK_TIMEOUT = 5.seconds
    }
}
