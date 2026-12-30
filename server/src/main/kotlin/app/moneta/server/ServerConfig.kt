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
    /** Личные коды формы баг-репорта: имя → код. Пусто — отправить можно только по ссылке из приложения. */
    val reportCodes: Map<String, String> = emptyMap(),
    /** Попыток с неверным кодом с одного IP в час; с верным кодом отправки не ограничены. */
    val reportFailedAttemptsPerHour: Int = 10,
    /** Каталог файлов видео баг-репортов; относительный путь — от рабочего каталога. */
    val reportFilesDir: String = "report-files",
    /** Предел одного видео в отчёте. */
    val reportVideoMaxBytes: Long = 50L * 1024 * 1024,
    /** Внешний адрес коннектора для Claude (`https://<домен>/mcp`), он же `resource` в OAuth. Пусто — коннектор выключен. */
    val connectorUrl: String = "",
    /** Сайт лендинга рядом с сервером (`https://<домен>`): туда ведёт QR входа в веб-версию. `null` — сайта нет. */
    val siteUrl: String? = null,
) {
    val connectorEnabled: Boolean get() = connectorUrl.isNotEmpty()

    // Секрет в логи не попадает.
    override fun toString(): String = "ServerConfig(dbUrl=$dbUrl, dbUser=$dbUser, port=$port, ratesEnabled=$ratesEnabled, reportFilesDir=$reportFilesDir)"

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
                reportCodes = parseReportCodes(env["MONETA_REPORT_CODES"].orEmpty()),
                reportFailedAttemptsPerHour = number("MONETA_REPORT_FAILED_ATTEMPTS_PER_HOUR", 10).toInt(),
                reportFilesDir = env["MONETA_REPORT_FILES_DIR"]?.takeIf { it.isNotBlank() } ?: "report-files",
                connectorUrl = parseConnectorUrl(env["MONETA_CONNECTOR_URL"].orEmpty()),
                siteUrl = parseSiteDomain(env["MONETA_SITE_DOMAIN"].orEmpty()),
            )
        }
    }
}

private const val MIN_REPORT_CODE_LENGTH = 8

/** `Имя=код,Имя=код`; код не короче [MIN_REPORT_CODE_LENGTH] и не повторяется. */
internal fun parseReportCodes(text: String): Map<String, String> {
    val codes = linkedMapOf<String, String>()
    text.split(',').map(String::trim).filter(String::isNotEmpty).forEach { entry ->
        val name = entry.substringBefore('=', "").trim()
        val code = entry.substringAfter('=', "").trim()
        if (name.isEmpty() || code.length < MIN_REPORT_CODE_LENGTH || name in codes || code in codes.values) {
            throw ConfigException("MONETA_REPORT_CODES must be 'Name=code,...' with unique names and codes of $MIN_REPORT_CODE_LENGTH+ chars")
        }
        codes[name] = code
    }
    return codes
}

/** `https://<домен>/mcp`; http — только для локальной проверки. */
internal fun parseConnectorUrl(text: String): String {
    val url = text.trim()
    if (url.isEmpty()) return ""
    val uri = runCatching { java.net.URI(url) }.getOrNull()
    val local = uri?.host == "localhost" || uri?.host == "127.0.0.1"
    val valid = uri != null && !uri.host.isNullOrEmpty() && (uri.scheme == "https" || uri.scheme == "http" && local) &&
        uri.path == CONNECTOR_PATH && uri.query == null && uri.fragment == null && uri.userInfo == null
    if (!valid) throw ConfigException("MONETA_CONNECTOR_URL must be https://<host>$CONNECTOR_PATH")
    return url
}

/** Переменная — адрес сайта для Caddy: бывает и со схемой, и списком. QR нужен один публичный домен. */
internal fun parseSiteDomain(text: String): String? =
    text.trim().lowercase().takeIf { Regex("([a-z0-9-]+\\.)+[a-z0-9-]+").matches(it) && !it.endsWith(".localhost") }?.let { "https://$it" }

const val CONNECTOR_PATH = "/mcp"
