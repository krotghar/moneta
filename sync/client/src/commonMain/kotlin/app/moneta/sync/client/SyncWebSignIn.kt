package app.moneta.sync.client

import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.WebSignInCheck
import app.moneta.sync.client.engine.SyncEngine

/** Approves the web version's sign-in on the sync server under this device's token. */
class SyncWebSignIn(private val engine: SyncEngine) : WebSignIn {

    override suspend fun memberName(): String? = engine.memberNameOrNull()

    override suspend fun inspect(code: String): WebSignInCheck = engine.signInRequest(
        onFailure = { WebSignInCheck.Failed(it) },
    ) {
        engine.inspectWebLogin(code)?.let { WebSignInCheck.Found(it.deviceName) } ?: WebSignInCheck.Failed(SignInResult.NotFound)
    }

    override suspend fun approve(code: String): SignInResult = engine.signInRequest(onFailure = { it }) {
        if (engine.approveWebLogin(code)) SignInResult.Approved else SignInResult.NotFound
    }
}
