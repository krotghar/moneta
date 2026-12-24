package app.moneta.sync.client

import app.moneta.core.model.common.ConnectorSignIn
import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.SignInResult
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.protocol.api.ConnectorLoginCodeRequest

/** Approves an assistant's sign-in to the connector on the sync server under this device's token. */
class SyncConnectorSignIn(
    private val engine: SyncEngine,
    private val api: SyncApi,
    private val tokens: SyncTokenStore,
) : ConnectorSignIn {

    override suspend fun memberName(): String? = engine.memberNameOrNull()

    override suspend fun inspect(code: String): ConnectorSignInCheck = engine.signInRequest(
        onFailure = { ConnectorSignInCheck.Failed(it) },
    ) {
        authorized(onMissing = ConnectorSignInCheck.Failed(SignInResult.NotInFamily)) { url, token ->
            try {
                val found = api.inspectConnectorLogin(url, token, ConnectorLoginCodeRequest(code, namesAssistant = true))
                ConnectorSignInCheck.Found(found.clientName, found.redirectHost, found.assistant, found.recipient)
            } catch (e: SyncApiException) {
                if (e.status != 404) throw e
                ConnectorSignInCheck.Failed(SignInResult.NotFound)
            }
        }
    }

    override suspend fun approve(code: String): SignInResult = engine.signInRequest(onFailure = { it }) {
        authorized(onMissing = SignInResult.NotInFamily) { url, token ->
            try {
                api.approveConnectorLogin(url, token, ConnectorLoginCodeRequest(code, namesAssistant = true))
                SignInResult.Approved
            } catch (e: SyncApiException) {
                if (e.status != 404) throw e
                SignInResult.NotFound
            }
        }
    }

    private suspend fun <T> authorized(onMissing: T, block: suspend (url: String, token: String) -> T): T {
        val url = engine.serverUrl() ?: return onMissing
        val token = tokens.read() ?: return onMissing
        return block(url, token)
    }
}
