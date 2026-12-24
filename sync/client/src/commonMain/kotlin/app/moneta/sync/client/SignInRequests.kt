package app.moneta.sync.client

import app.moneta.core.model.common.SignInResult
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.engine.SyncEngine
import kotlin.coroutines.cancellation.CancellationException

/** The member of this device; `null` — not in a family or it cannot be read. */
internal suspend fun SyncEngine.memberNameOrNull(): String? = try {
    memberName()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** A request that approves a sign-in by its code: whatever goes wrong becomes a [SignInResult] for [onFailure]. */
internal suspend fun <T> SyncEngine.signInRequest(onFailure: (SignInResult) -> T, block: suspend () -> T): T {
    val active = try {
        isActive()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
    if (!active) return onFailure(SignInResult.NotInFamily)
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
