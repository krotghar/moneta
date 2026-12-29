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
    /** [DeviceKinds]; старый сервер поле не шлёт — значит приложение. */
    val kind: String = DeviceKinds.APP,
    /** Только у [DeviceKinds.AI]: устройство, с которого разрешили доступ; отзывается вместе с ним. */
    val approvedBy: String? = null,
)

object DeviceKinds {
    const val APP = "app"

    /** Вкладка веб-версии: вход кодом с телефона, отзывается сервером после простоя. */
    const val WEB = "web"

    /** Коннектор Claude или Gemini: вход кодом с телефона, ходит со своими токенами OAuth, отзывается сервером после простоя. */
    const val AI = "ai"
}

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

/** Подтверждение входа на сайт отчётов кодом, который показывает сайт. */
@Serializable
data class ReportLoginApproveRequest(val code: String)

/**
 * Начало входа в веб-версию: имя, под которым браузер появится среди устройств семьи. [remember] — браузер держит вход
 * в cookie: токен в ответ не попадает, вместо него [WebCookieToken]. Веб до 1.3.3 поля не шлёт и получает токен.
 */
@Serializable
data class WebLoginStartRequest(val deviceName: String, val remember: Boolean = false)

/**
 * [id] — для опроса (держит только браузер), [code] — показывается человеку и вводится на телефоне. [site] — сайт, ссылки
 * которого открывает приложение; `null` — такого нет.
 */
@Serializable
data class WebLoginStartResponse(val id: String, val code: String, val expiresAt: Long, val site: String? = null)

/** [session] — только в ответе со статусом [APPROVED], и только один раз. */
@Serializable
data class WebLoginStatusResponse(val status: String, val session: SessionResponse? = null) {
    companion object {
        const val PENDING = "pending"
        const val APPROVED = "approved"
    }
}

/**
 * То, что вкладка шлёт вместо токена: сам токен в cookie, недоступной странице. Id устройства не даёт вкладке с данными
 * одного входа говорить от имени другого, если cookie тем временем сменилась.
 */
object WebCookieToken {
    private const val PREFIX = "web:"

    fun of(deviceId: String): String = PREFIX + deviceId

    /** Id устройства; `null` — это обычный токен. */
    fun deviceIdOf(token: String): String? = if (token.startsWith(PREFIX)) token.removePrefix(PREFIX) else null
}

/** Код веб-входа, набранный на телефоне: для показа «что подтверждаете» и для подтверждения. */
@Serializable
data class WebLoginCodeRequest(val code: String)

/** Что увидит человек перед подтверждением: имя браузера из [WebLoginStartRequest]. */
@Serializable
data class WebLoginInspectResponse(val deviceName: String, val expiresAt: Long)

/**
 * Код со страницы подключения помощника, набранный на телефоне. [namesAssistant] — приложение покажет, кто подключается и
 * кому уйдут данные; 1.1.0 его не шлёт и всегда пишет «Claude», поэтому других помощников ему подтверждать нельзя.
 */
@Serializable
data class ConnectorLoginCodeRequest(val code: String, val namesAssistant: Boolean = false)

/**
 * Что увидит человек перед подтверждением. [clientName] сервер выбирает по [redirectHost], а тот взят из запроса: это не
 * подтверждение, что подключается именно этот помощник. Доступ получит тот, у кого открыта страница с кодом.
 * [assistant] и [recipient] — помощник и чьи серверы получат данные; сервер 1.1.0 их не шлёт, он знает только Claude.
 */
@Serializable
data class ConnectorLoginInspectResponse(
    val clientName: String,
    val redirectHost: String,
    val expiresAt: Long,
    val assistant: String = "Claude",
    val recipient: String = "Anthropic",
)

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

    /** `POST` без токена, тело [WebLoginStartRequest] — [WebLoginStartResponse]. */
    const val WEB_LOGIN = "/v1/web/login"

    /** `GET` без токена — [WebLoginStatusResponse]; 404 — запроса нет или он истёк. */
    const val WEB_LOGIN_STATUS = "/v1/web/login/{id}"

    /** `GET` с cookie входа — [SessionResponse] этого браузера и новый срок cookie; 401 — входа нет. */
    const val WEB_SESSION = "/v1/web/session"

    /** `POST` под токеном устройства, тело [WebLoginCodeRequest] — [WebLoginInspectResponse]; 404 — запроса нет. */
    const val WEB_LOGIN_INSPECT = "/v1/web/login/inspect"

    /** `POST` под токеном устройства, тело [WebLoginCodeRequest]; 204 — вход подтверждён, 404 — запроса нет. */
    const val WEB_LOGIN_APPROVE = "/v1/web/login/approve"

    /** `POST` под токеном приложения, тело [ConnectorLoginCodeRequest] — [ConnectorLoginInspectResponse]; 404 — запроса нет. */
    const val CONNECTOR_LOGIN_INSPECT = "/v1/connector/login/inspect"

    /** `POST` под токеном приложения, тело [ConnectorLoginCodeRequest]; 204 — доступ разрешён, 404 — запроса нет. */
    const val CONNECTOR_LOGIN_APPROVE = "/v1/connector/login/approve"

    /** `POST`, заголовок [SyncHeaders.BOOTSTRAP_SECRET]; восстановление владельца. */
    const val OWNER_INVITES = "/v1/families/{familyId}/owner-invites"

    fun device(id: String): String = "/v1/devices/$id"
    fun webLoginStatus(id: String): String = "/v1/web/login/$id"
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
