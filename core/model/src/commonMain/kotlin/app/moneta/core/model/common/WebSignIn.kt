package app.moneta.core.model.common

/** Sign-in to the web version by the code its page shows: the browser becomes a device of this device's member. */
interface WebSignIn {
    /** Whose data the browser gets after approval; `null` — this device cannot approve (not in a family). */
    suspend fun memberName(): String?

    /** What is being approved: the browser waiting for the [code]. */
    suspend fun inspect(code: String): WebSignInCheck

    suspend fun approve(code: String): SignInResult

    companion object {
        val None: WebSignIn = object : WebSignIn {
            override suspend fun memberName(): String? = null

            override suspend fun inspect(code: String): WebSignInCheck = WebSignInCheck.Failed(SignInResult.NotInFamily)

            override suspend fun approve(code: String) = SignInResult.NotInFamily
        }
    }
}

sealed interface WebSignInCheck {
    /** [browser] — the name the browser gave itself; it is shown in quotes, it proves nothing. */
    data class Found(val browser: String) : WebSignInCheck

    data class Failed(val reason: SignInResult) : WebSignInCheck
}
