package app.moneta.server.report

import app.moneta.server.auth.TokenGenerator
import app.moneta.server.auth.secretMatches
import app.moneta.server.db.Db
import app.moneta.server.db.query
import io.ktor.server.application.ApplicationCall
import java.util.UUID
import kotlin.time.Clock

/** Кто может отправить отчёт: личный код, одноразовая ссылка из приложения или вход на сайт через приложение. */
class ReportAccess(
    private val db: Db,
    private val codes: Map<String, String>,
    bootstrapSecret: String,
    clock: Clock,
    tokens: TokenGenerator,
) {
    val links = ReportLinks(clock, tokens)
    val sessions = ReportSessions(bootstrapSecret, clock)
    val logins = ReportLogins(clock)

    /** «Участник (устройство)»; `null` — устройства нет или его отозвали. */
    suspend fun deviceReporter(deviceId: UUID): String? = db.inTx { c ->
        c.query(
            "select m.name, d.name from device d join member m on m.id = d.member_id where d.id = ? and d.revoked_at is null",
            deviceId,
        ) { "${it.getString(1)} (${it.getString(2)})" }.singleOrNull()
    }

    /** Отправитель по заголовкам запроса; `null` — ни кода, ни ссылки, ни входа или они неверные. */
    suspend fun reporterOf(call: ApplicationCall): String? {
        val headers = call.request.headers
        headers[ReportPaths.TOKEN_HEADER]?.let { return links.reporterOf(it) }
        headers[ReportPaths.SESSION_HEADER]?.let { token -> return sessions.verify(token)?.let { deviceReporter(it.deviceId) } }
        val given = headers[ReportPaths.CODE_HEADER] ?: return null
        // Проверяются все коды, чтобы время ответа не выдавало, какой совпал.
        return codes.entries.fold(null as String?) { found, (name, code) -> if (secretMatches(given, code)) name else found }
    }
}
