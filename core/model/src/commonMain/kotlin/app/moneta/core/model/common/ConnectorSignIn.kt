package app.moneta.core.model.common

/** Lets Claude into the family by the code the connector's page shows: it becomes a device of this device's member. */
interface ConnectorSignIn {
    /** Whose data Claude gets after approval; `null` — this device cannot approve (not in a family). */
    suspend fun memberName(): String?

    /** What is being approved: the client waiting for the [code]. */
    suspend fun inspect(code: String): ConnectorSignInCheck

    suspend fun approve(code: String): SignInResult

    companion object {
        val None: ConnectorSignIn = object : ConnectorSignIn {
            override suspend fun memberName(): String? = null

            override suspend fun inspect(code: String): ConnectorSignInCheck = ConnectorSignInCheck.Failed(SignInResult.NotInFamily)

            override suspend fun approve(code: String) = SignInResult.NotInFamily
        }
    }
}

sealed interface ConnectorSignInCheck {
    /** [client] is named by the server after [redirectHost], where the access goes. */
    data class Found(val client: String, val redirectHost: String) : ConnectorSignInCheck

    data class Failed(val reason: SignInResult) : ConnectorSignInCheck
}
