package app.moneta.server.auth

import app.moneta.server.ApiException
import app.moneta.server.ServerDeps
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.parseUuid
import app.moneta.server.ts
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.CreateFamilyRequest
import app.moneta.sync.protocol.api.CreateInviteResponse
import app.moneta.sync.protocol.api.DeviceDto
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.JoinRequest
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.security.MessageDigest
import java.sql.Connection
import java.util.UUID

val AUTH_RATE_LIMIT = RateLimitName("auth")

private const val MAX_NAME_LENGTH = 200

/** 404, если секрет не задан; 403, если заголовок не совпал. */
fun checkBootstrapSecret(call: ApplicationCall, configured: String) {
    if (configured.isEmpty()) throw ApiException(HttpStatusCode.NotFound, ApiErrors.BOOTSTRAP_DISABLED)
    if (!secretMatches(call.request.headers[SyncHeaders.BOOTSTRAP_SECRET].orEmpty(), configured)) {
        throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)
    }
}

// Сравнение хешей: время не зависит от длины секрета.
fun secretMatches(given: String, configured: String): Boolean =
    MessageDigest.isEqual(TokenHasher.hash(given), TokenHasher.hash(configured))

/** Создаёт устройство участника и возвращает сессию с открытым токеном (в БД — только хеш). */
fun insertDevice(
    c: Connection,
    deps: ServerDeps,
    familyId: UUID,
    memberId: UUID,
    role: Role,
    deviceName: String,
    kind: String,
    remembered: Boolean = false,
): SessionResponse {
    val deviceId = UUID.randomUUID()
    val token = deps.tokens.deviceToken()
    val now = deps.clock.millis()
    c.update(
        "insert into device (id, family_id, member_id, name, token_hash, created_at, kind, remembered) values (?, ?, ?, ?, ?, ?, ?, ?)",
        deviceId, familyId, memberId, deviceName, TokenHasher.hash(token), ts(now), kind, remembered,
    )
    return SessionResponse(familyId.toString(), memberId.toString(), deviceId.toString(), role, token, now)
}

fun Route.authRoutes(deps: ServerDeps, auth: DeviceAuth) {
    val db = deps.db
    val clock = deps.clock
    val tokens = deps.tokens

    fun requireName(value: String): String {
        val name = value.trim()
        if (name.isEmpty() || name.length > MAX_NAME_LENGTH) throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Invalid name")
        return name
    }

    fun createDevice(c: Connection, familyId: UUID, memberId: UUID, role: Role, deviceName: String): SessionResponse =
        insertDevice(c, deps, familyId, memberId, role, deviceName, DeviceKinds.APP)

    fun createInvite(c: Connection, familyId: UUID, forOwner: Boolean, createdBy: UUID?): CreateInviteResponse {
        val code = tokens.inviteCode()
        val id = UUID.randomUUID()
        val now = clock.millis()
        val expires = now + deps.config.inviteTtlHours * 3_600_000
        c.update(
            "insert into invite (id, family_id, for_owner, code_hash, created_by_device, created_at, expires_at) values (?, ?, ?, ?, ?, ?, ?)",
            id, familyId, forOwner, TokenHasher.hash(TokenGenerator.normalizeCode(code)), createdBy, ts(now), ts(expires),
        )
        return CreateInviteResponse(id.toString(), code, expires)
    }

    rateLimit(AUTH_RATE_LIMIT) {
        post(SyncPaths.FAMILIES) {
            checkBootstrapSecret(call, deps.config.bootstrapSecret)
            val request = call.receive<CreateFamilyRequest>()
            val familyName = requireName(request.familyName)
            val memberName = requireName(request.memberName)
            val deviceName = requireName(request.deviceName)
            val session = db.inTx { c ->
                val familyId = UUID.randomUUID()
                val requested = parseUuid(request.memberId)
                val taken = requested != null && c.query("select 1 from member where id = ?", requested) { 1 }.isNotEmpty()
                val memberId = if (requested != null && !taken) requested else UUID.randomUUID()
                c.update("insert into family (id, name, created_at) values (?, ?, ?)", familyId, familyName, ts(clock.millis()))
                c.update(
                    "insert into member (id, family_id, name, role, created_at) values (?, ?, ?, 'OWNER', ?)",
                    memberId, familyId, memberName, ts(clock.millis()),
                )
                createDevice(c, familyId, memberId, Role.OWNER, deviceName)
            }
            call.respond(HttpStatusCode.Created, session)
        }

        post(SyncPaths.JOIN) {
            val request = call.receive<JoinRequest>()
            val memberName = requireName(request.memberName)
            val deviceName = requireName(request.deviceName)
            val hash = TokenHasher.hash(TokenGenerator.normalizeCode(request.code))
            val session = db.inTx { c ->
                val now = clock.millis()
                val invite = c.query(
                    "select id, family_id, for_owner, expires_at, used_at from invite where code_hash = ? for update",
                    hash,
                ) { rs ->
                    Invite(
                        rs.getObject(1, UUID::class.java),
                        rs.getObject(2, UUID::class.java),
                        rs.getBoolean(3),
                        rs.getTimestamp(4).time,
                        rs.getTimestamp(5) != null,
                    )
                }.firstOrNull()
                if (invite == null || invite.used || invite.expiresAt <= now) {
                    throw ApiException(HttpStatusCode.BadRequest, ApiErrors.INVITE_INVALID)
                }
                val session = if (invite.forOwner) {
                    // Восстановление владельца: новое устройство самого старого OWNER семьи.
                    val owner = c.query(
                        "select id from member where family_id = ? and role = 'OWNER' order by created_at, id limit 1",
                        invite.familyId,
                    ) { it.getObject(1, UUID::class.java) }.single()
                    createDevice(c, invite.familyId, owner, Role.OWNER, deviceName)
                } else {
                    val memberId = UUID.randomUUID()
                    c.update(
                        "insert into member (id, family_id, name, role, created_at) values (?, ?, ?, 'MEMBER', ?)",
                        memberId, invite.familyId, memberName, ts(now),
                    )
                    createDevice(c, invite.familyId, memberId, Role.MEMBER, deviceName)
                }
                c.update(
                    "update invite set used_at = ?, used_by_device = ? where id = ?",
                    ts(now), UUID.fromString(session.deviceId), invite.id,
                )
                session
            }
            call.respond(HttpStatusCode.Created, session)
        }

        post(SyncPaths.OWNER_INVITES) {
            checkBootstrapSecret(call, deps.config.bootstrapSecret)
            val familyId = parseUuid(call.parameters["familyId"]) ?: throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            val response = db.inTx { c ->
                val familyExists = c.query("select 1 from family where id = ?", familyId) { 1 }.isNotEmpty()
                if (!familyExists) throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
                createInvite(c, familyId, true, null)
            }
            call.respond(HttpStatusCode.Created, response)
        }
    }

    post(SyncPaths.INVITES) {
        val principal = auth.authenticateApp(call)
        if (principal.role != Role.OWNER) throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)
        val response = db.inTx { c -> createInvite(c, principal.familyId, false, principal.deviceId) }
        call.respond(HttpStatusCode.Created, response)
    }

    get(SyncPaths.FAMILY) {
        val principal = auth.authenticate(call)
        val response = db.inTx { c ->
            auth.revokeIdle(c, principal.familyId)
            val name = c.query("select name from family where id = ?", principal.familyId) { it.getString(1) }.single()
            val members = c.query(
                "select id, name, role, created_at from member where family_id = ? order by created_at, id",
                principal.familyId,
            ) { MemberDto(it.getString(1), it.getString(2), Role.valueOf(it.getString(3)), it.getTimestamp(4).time) }
            val devices = c.query(
                "select id, member_id, name, created_at, last_seen_at, revoked_at, kind, approved_by from device where family_id = ? order by created_at, id",
                principal.familyId,
            ) {
                DeviceDto(
                    it.getString(1), it.getString(2), it.getString(3), it.getTimestamp(4).time,
                    it.getTimestamp(5)?.time, it.getTimestamp(6)?.time, it.getString(7), it.getString(8),
                )
            }
            FamilyResponse(principal.familyId.toString(), name, members, devices, principal.deviceId.toString())
        }
        call.respond(response)
    }

    delete(SyncPaths.DEVICE) {
        val principal = auth.authenticate(call)
        val targetId = parseUuid(call.parameters["id"]) ?: throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
        db.inTx { c ->
            // Блокировка семьи: два параллельных отзыва не оставят семью без активного устройства владельца.
            c.query("select 1 from family where id = ? for update", principal.familyId) { 1 }
            val target = c.query(
                """select m.role, d.revoked_at is not null, d.member_id, d.kind from device d join member m on m.id = d.member_id
                   where d.id = ? and d.family_id = ? for update of d""",
                targetId, principal.familyId,
            ) { RevokeTarget(Role.valueOf(it.getString(1)), it.getBoolean(2), it.getObject(3, UUID::class.java), it.getString(4)) }
                .firstOrNull()
                ?: throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            // Не приложение (вкладка) — только себя («Выйти»); участник — устройства своего участника; владелец — любые.
            val allowed = when {
                principal.kind != DeviceKinds.APP -> targetId == principal.deviceId
                principal.role == Role.OWNER -> true
                else -> target.memberId == principal.memberId
            }
            if (!allowed) {
                throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)
            }
            if (!target.revoked) {
                // Веб-вкладка исчезает с закрытием: последним устройством владельца считается только приложение.
                if (target.role == Role.OWNER && target.kind == DeviceKinds.APP) {
                    val others = c.query(
                        """select count(*) from device d join member m on m.id = d.member_id
                           where d.family_id = ? and m.role = 'OWNER' and d.revoked_at is null and d.kind = 'app' and d.id <> ?""",
                        principal.familyId, targetId,
                    ) { it.getLong(1) }.single()
                    if (others == 0L) throw ApiException(HttpStatusCode.Conflict, ApiErrors.LAST_OWNER_DEVICE)
                }
                val now = ts(clock.millis())
                c.update("update device set revoked_at = ? where id = ?", now, targetId)
                // Claude, подключённый с этого устройства, теряет доступ вместе с ним: иначе доступ остался бы у вора телефона.
                c.update(
                    """update device set revoked_at = ? where revoked_at is null and id in
                       (select id from device where approved_by = ? and revoked_at is null order by id for update)""",
                    now, targetId,
                )
            }
        }
        if (principal.byCookie && targetId == principal.deviceId) call.forgetWebCookie()
        call.respond(HttpStatusCode.NoContent)
    }
}

private class RevokeTarget(val role: Role, val revoked: Boolean, val memberId: UUID, val kind: String)

private class Invite(val id: UUID, val familyId: UUID, val forOwner: Boolean, val expiresAt: Long, val used: Boolean)
