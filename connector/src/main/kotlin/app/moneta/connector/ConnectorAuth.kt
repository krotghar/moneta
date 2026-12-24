package app.moneta.connector

import java.util.UUID

/**
 * От чьего имени идёт вызов: коннектор — обычное устройство [deviceId] участника [memberId] семьи [familyId].
 * [confirmWrites] — помощник спрашивает человека только перед инструментами с пометкой `destructiveHint` (Gemini).
 */
data class ConnectorPrincipal(val familyId: UUID, val memberId: UUID, val deviceId: UUID, val confirmWrites: Boolean = false)

/** Вход коннектора: проверяет access-токен каждого запроса к `/mcp`. */
interface ConnectorTokenVerifier {
    /** Адрес метаданных ресурса (RFC 9728) для `WWW-Authenticate` в ответе 401. */
    val resourceMetadataUrl: String

    /** `null` — токен неизвестен, просрочен, выдан другому ресурсу или устройство отозвано: `/mcp` отвечает 401. */
    suspend fun verify(accessToken: String): ConnectorPrincipal?
}
