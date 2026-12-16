package app.moneta.sync.client

import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.WebSignInCheck
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.engine.SyncEngine
import kotlin.coroutines.cancellation.CancellationException

/** Approves the web version's sign-in on the sync server under this device's token. */
class SyncWebSignIn(private val engine: SyncEngine) : WebSignIn {

    override suspend fun memberName(): String? = try {
        engine.memberName()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    override suspend fun inspect(code: String): WebSignInCheck = request(
        onFailure = { WebSignInCheck.Failed(it) },
    ) {
        engine.inspectWebLogin(code)?.let { WebSignInCheck.Found(it.deviceName) } ?: WebSignInCheck.Failed(SignInResult.NotFound)
    }

    override suspend fun approve(code: String): SignInResult = request(onFailure = { it }) {
        if (engine.approveWebLogin(code)) SignInResult.Approved else SignInResult.NotFound
    }

    private suspend fun <T> request(onFailure: (SignInResult) -> T, block: suspend () -> T): T {
        if (!isActive()) return onFailure(SignInResult.NotInFamily)
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncApiException) {
            onFailure(
                when (e.status) {
                    401 -> SignInResult.NotInFamily
                    429 -> SignInResult.RateLimited
                    else -> SignInResult.ServerError
                },
            )
        } catch (_: Exception) {
            onFailure(SignInResult.Offline)
        }
    }

    private suspend fun isActive(): Boolean = try {
        engine.isActive()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}
