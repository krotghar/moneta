package app.moneta.server.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Random

object TokenHasher {
    fun hash(secret: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))
}

/** [random] подменяется в тестах; в проде — [SecureRandom]. */
class TokenGenerator(private val random: Random = SecureRandom()) {

    /** `mt_` + base64url(32 случайных байта). */
    fun deviceToken(): String = secret("mt_")

    /** `rl_` + base64url(32 случайных байта) — ссылка на форму баг-репорта. */
    fun reportLinkToken(): String = secret("rl_")

    /** Вход помощника: токены доступа и обновления, код авторизации, идентификатор клиента (он не секрет) и его секрет. */
    fun oauthAccessToken(): String = secret("mca_")
    fun oauthRefreshToken(): String = secret("mcr_")
    fun oauthCode(): String = secret("mcc_")
    fun oauthClientId(): String = secret("mcid_")
    fun oauthClientSecret(): String = secret("mcs_")

    /** 8 символов Crockford base32 (без `I L O U`), показ `XXXX-XXXX`. */
    fun inviteCode(): String {
        val raw = CharArray(CODE_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] }
        return String(raw, 0, 4) + "-" + String(raw, 4, 4)
    }

    private fun secret(prefix: String): String {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val TOKEN_BYTES = 32
        private const val CODE_LENGTH = 8

        /** Верхний регистр, без дефиса и пробелов, `O→0`, `I/L→1`. */
        fun normalizeCode(input: String): String = input.uppercase()
            .filterNot { it == '-' || it.isWhitespace() }
            .map { c ->
                when (c) {
                    'O' -> '0'
                    'I', 'L' -> '1'
                    else -> c
                }
            }
            .joinToString("")
    }
}
