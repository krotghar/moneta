package app.moneta.sync.protocol.api

import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** JSON-конфиг протокола. `ignoreUnknownKeys` — чтобы старый клиент переживал новые поля ответов. */
val SyncJson: Json = Json {
    encodeDefaults = false
    explicitNulls = true
    ignoreUnknownKeys = true
}

@Serializable(with = RoleSerializer::class)
enum class Role {
    OWNER,
    MEMBER,

    /** Значение, которого этот клиент не знает (новый сервер); сервер его не отдаёт. */
    UNKNOWN,
}

@Serializable
data class CreateFamilyRequest(
    val familyName: String,
    val memberName: String,
    val deviceName: String,
    /** Локальный `authorId` клиента: чтобы уже созданные записи владельца показывали его автором. */
    val memberId: String? = null,
)

@Serializable
data class JoinRequest(val code: String, val memberName: String, val deviceName: String)

@Serializable
data class SessionResponse(
    val familyId: String,
    val memberId: String,
    val deviceId: String,
    val role: Role,
    val token: String,
    val serverTime: Long,
)

/** Ответ `POST /v1/invites` и `POST /v1/families/{familyId}/owner-invites`. */
@Serializable
data class CreateInviteResponse(val inviteId: String, val code: String, val expiresAt: Long)

@Serializable
data class MemberDto(val id: String, val name: String, val role: Role, val createdAt: Long)

@Serializable
data class DeviceDto(
    val id: String,
    val memberId: String,
    val name: String,
    val createdAt: Long,
    val lastSeenAt: Long? = null,
    val revokedAt: Long? = null,
)

@Serializable
data class FamilyResponse(
    val familyId: String,
    val name: String,
    val members: List<MemberDto>,
    val devices: List<DeviceDto>,
    val currentDeviceId: String,
)

@Serializable
data class PushRequest(val records: List<SyncRecord>)

@Serializable(with = RejectReasonSerializer::class)
enum class RejectReason {
    UNKNOWN_FIELD,
    INVALID_VALUE,
    INCOMPLETE_GROUP,
    MISSING_META,
    INVALID_ID,
    NOT_SYNCED,

    /** Причина, которой этот клиент не знает (новый сервер); сервер её не отдаёт. */
    UNKNOWN,
}

@Serializable
data class Rejection(
    val type: EntityType,
    val id: String,
    val reason: RejectReason,
    val detail: String? = null,
)

@Serializable
data class PushResponse(
    val accepted: Int,
    val unchanged: Int,
    val clamped: Int,
    val rejected: List<Rejection>,
    val revision: Long,
    val serverTime: Long,
)

@Serializable
data class PullResponse(
    /** Записи неизвестных этому клиенту типов при разборе пропускаются (см. [SkippingUnknownTypesSerializer]). */
    @Serializable(with = SkippingUnknownTypesSerializer::class) val records: List<SyncRecord>,
    /** Курсор для следующего запроса. */
    val after: Long,
    val hasMore: Boolean,
    val serverTime: Long,
)

@Serializable(with = OfficialRateSourceSerializer::class)
enum class OfficialRateSource {
    CBA,
    MARKET,

    /** Источник, которого этот клиент не знает (новый сервер): такую строку клиент пропускает. */
    UNKNOWN,
}

@Serializable
data class OfficialRateDto(
    val date: String,
    val currency: String,
    val rate: Long,
    val source: OfficialRateSource,
    val fetchedAt: Long,
)

@Serializable
data class BankRateDto(
    val date: String,
    val bank: String,
    val type: String,
    val currency: String,
    val buy: Long? = null,
    val sell: Long? = null,
    val fetchedAt: Long,
)

@Serializable
data class RatesResponse(
    val official: List<OfficialRateDto>,
    val bank: List<BankRateDto>,
    val after: Long,
    val hasMore: Boolean,
)

@Serializable
data class ApiError(val error: String, val message: String? = null)

/** Одноразовая ссылка на форму баг-репорта: [token] уходит в адрес формы, действует до [expiresAt]. */
@Serializable
data class ReportLinkResponse(val token: String, val expiresAt: Long)

/** Подтверждение входа на сайт отчётов: [id] из ссылки `moneta://report-login` или [code], набранный руками. */
@Serializable
data class ReportLoginApproveRequest(val id: String? = null, val code: String? = null)

object ApiErrors {
    const val UNAUTHORIZED = "unauthorized"
    const val DEVICE_REVOKED = "device_revoked"
    const val FORBIDDEN = "forbidden"
    const val INVITE_INVALID = "invite_invalid"
    const val BOOTSTRAP_DISABLED = "bootstrap_disabled"
    const val BATCH_TOO_LARGE = "batch_too_large"
    const val BAD_REQUEST = "bad_request"
    const val RATE_LIMITED = "rate_limited"
    const val UNSUPPORTED_VERSION = "unsupported_version"
    const val LAST_OWNER_DEVICE = "last_owner_device"
    const val NOT_FOUND = "not_found"
    const val INTERNAL = "internal"
}

object SyncPaths {
    const val HEALTH = "/v1/health"
    const val FAMILIES = "/v1/families"
    const val JOIN = "/v1/join"
    const val FAMILY = "/v1/family"
    const val INVITES = "/v1/invites"
    const val DEVICE = "/v1/devices/{id}"
    const val PUSH = "/v1/sync/push"
    const val PULL = "/v1/sync/pull"
    const val RATES = "/v1/rates"

    /** `POST` под токеном устройства — [ReportLinkResponse]. */
    const val REPORT_LINK = "/v1/reports/link"

    /** `POST` под токеном устройства, тело [ReportLoginApproveRequest]; 204 — вход подтверждён, 404 — запроса нет. */
    const val REPORT_LOGIN_APPROVE = "/v1/reports/login/approve"

    /** `POST`, заголовок [SyncHeaders.BOOTSTRAP_SECRET]; восстановление владельца. */
    const val OWNER_INVITES = "/v1/families/{familyId}/owner-invites"

    fun device(id: String): String = "/v1/devices/$id"
    fun ownerInvites(familyId: String): String = "/v1/families/$familyId/owner-invites"
}

object SyncHeaders {
    const val BOOTSTRAP_SECRET = "X-Bootstrap-Secret"

    /** Версия протокола: клиент шлёт её в каждом запросе, сервер возвращает свою в каждом ответе. */
    const val PROTOCOL_VERSION = "X-Moneta-Protocol"
}

object SyncLimits {
    /** Версия протокола; запрос с другой версией сервер отклоняет `426 unsupported_version`. Нет заголовка = 1. */
    const val PROTOCOL_VERSION = 1

    const val PUSH_MAX_RECORDS = 500
    const val PULL_DEFAULT_LIMIT = 500
    const val PULL_MAX_LIMIT = 2000
    const val CLOCK_SKEW_CLAMP_MILLIS = 5L * 60 * 1000
}
