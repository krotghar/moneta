package app.moneta.server

class ConfigException(message: String) : Exception(message)

data class ServerConfig(
    val dbUrl: String,
    val dbUser: String,
    val dbPassword: String,
    /** Пусто — бутстрап семьи и восстановление владельца выключены (404). */
    val bootstrapSecret: String = "",
    val port: Int = 8080,
    val ratesEnabled: Boolean = true,
    val inviteTtlHours: Long = 24,
    val authRateLimitPerMinute: Int = 10,
) {
    // Секрет в логи не попадает.
    override fun toString(): String = "ServerConfig(dbUrl=$dbUrl, dbUser=$dbUser, port=$port, ratesEnabled=$ratesEnabled)"

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            fun required(name: String): String =
                env[name]?.takeIf { it.isNotBlank() } ?: throw ConfigException("Environment variable $name is required")
            fun number(name: String, default: Long): Long =
                env[name]?.takeIf { it.isNotBlank() }?.let {
                    it.toLongOrNull() ?: throw ConfigException("Environment variable $name must be a number")
                } ?: default
            return ServerConfig(
                dbUrl = required("MONETA_DB_URL"),
                dbUser = required("MONETA_DB_USER"),
                dbPassword = required("MONETA_DB_PASSWORD"),
                bootstrapSecret = env["MONETA_BOOTSTRAP_SECRET"].orEmpty(),
                port = number("MONETA_PORT", 8080).toInt(),
                ratesEnabled = env["MONETA_RATES_ENABLED"]?.lowercase() != "false",
                inviteTtlHours = number("MONETA_INVITE_TTL_HOURS", 24),
                authRateLimitPerMinute = number("MONETA_AUTH_RATE_LIMIT_PER_MINUTE", 10).toInt(),
            )
        }
    }
}
