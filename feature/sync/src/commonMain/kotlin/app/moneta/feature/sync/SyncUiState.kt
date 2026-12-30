package app.moneta.feature.sync

import app.moneta.core.model.common.JoinLink
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.Role

internal enum class SyncForm { Create, Join }

private val TEMPORARY_KINDS = setOf(DeviceKinds.WEB, DeviceKinds.AI)

internal data class SyncUiState(
    val screen: SyncScreenState = SyncScreenState.NotConnected,
    val savedServerUrl: String? = null,
    val joinPrefill: JoinLink? = null,
    val form: SyncForm? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val invite: InviteUi? = null,
    /** Records of the family received while joining; `null` — the server has not let in yet. */
    val received: Int? = null,
    /** Edits the other tabs of this browser have not sent: «Выйти» signs them out too. */
    val unsentElsewhere: Long = 0,
)

internal sealed interface SyncScreenState {
    data object NotConnected : SyncScreenState

    data class Connected(
        val familyName: String?,
        val isOwner: Boolean,
        val running: Boolean,
        val lastSyncAt: Long?,
        val pending: Long,
        val problem: String?,
        val members: List<MemberUi>,
        /** [syncAlert] of the status, for the wide window. */
        val alert: String? = null,
    ) : SyncScreenState

    data object Revoked : SyncScreenState

    data object Outdated : SyncScreenState
}

internal data class MemberUi(val id: String, val name: String, val isOwner: Boolean, val devices: List<DeviceUi>)

internal data class DeviceUi(
    val id: String,
    val name: String,
    val isCurrent: Boolean,
    val revoked: Boolean,
    val lastSeenAt: Long?,
    val canRevoke: Boolean,
    val isWeb: Boolean = false,
    val isAi: Boolean = false,
    /** Names of the live assistants (Claude, Gemini) approved on this device: revoking it cuts them off too. */
    val assistants: List<String> = emptyList(),
    val createdAt: Long = 0,
)

internal data class InviteUi(val code: String, val expiresAt: Long, val link: String)

/** The invitation to show: the link carries the family server [server]; a device in a family always has one. */
internal fun inviteUi(code: String, expiresAt: Long, server: String?, ourServer: String?): InviteUi =
    InviteUi(code, expiresAt, inviteLink(checkNotNull(server) { "A family device has no saved server address" }, code, ourServer))

internal fun screenState(status: SyncStatus, family: FamilyResponse?, tab: Boolean = isWebTab): SyncScreenState = when (status) {
    SyncStatus.NotConnected -> SyncScreenState.NotConnected
    SyncStatus.Revoked -> SyncScreenState.Revoked
    SyncStatus.Outdated -> SyncScreenState.Outdated
    is SyncStatus.Connected -> {
        val isOwner = status.role == Role.OWNER
        val problems = listOfNotNull(
            status.problem?.takeUnless { status.running }?.let(::problemText),
            status.rejected.takeIf { it > 0 }?.let(::rejectedText),
        )
        SyncScreenState.Connected(
            familyName = status.familyName ?: family?.name,
            isOwner = isOwner,
            running = status.running,
            lastSyncAt = status.lastSyncAt,
            pending = status.pending,
            problem = problems.joinToString("\n").ifEmpty { null },
            alert = syncAlert(status.problem, status.pending, status.rejected, tab),
            members = family?.let { members(it, currentDeviceId = status.deviceId, viewerIsOwner = isOwner, tab = tab) }.orEmpty(),
        )
    }
}

/**
 * Owners first, then by joining time; inside a member — active devices before the revoked ones. Revoked web tabs and
 * assistant connections are hidden: every new one is a new device, so they would pile up. The owner revokes any other device, a member — other
 * devices of its own member (its web tabs). A web [tab] revokes nothing: it may only leave.
 */
internal fun members(
    family: FamilyResponse,
    currentDeviceId: String,
    viewerIsOwner: Boolean,
    tab: Boolean,
): List<MemberUi> {
    val viewerMemberId = family.devices.firstOrNull { it.id == currentDeviceId }?.memberId
    return family.members
        .sortedWith(compareBy({ it.role != Role.OWNER }, { it.createdAt }))
        .map { member ->
            MemberUi(
                id = member.id,
                name = member.name,
                isOwner = member.role == Role.OWNER,
                devices = family.devices
                    .filter { it.memberId == member.id && (it.kind !in TEMPORARY_KINDS || it.revokedAt == null) }
                    .sortedWith(compareBy({ it.revokedAt != null }, { it.createdAt }))
                    .map { device ->
                        val isCurrent = device.id == currentDeviceId
                        val revoked = device.revokedAt != null
                        DeviceUi(
                            id = device.id,
                            name = device.name,
                            isCurrent = isCurrent,
                            revoked = revoked,
                            lastSeenAt = device.lastSeenAt,
                            canRevoke = !tab && (viewerIsOwner || device.memberId == viewerMemberId) && !isCurrent && !revoked,
                            isWeb = device.kind == DeviceKinds.WEB,
                            isAi = device.kind == DeviceKinds.AI,
                            assistants = family.devices
                                .filter { it.kind == DeviceKinds.AI && it.revokedAt == null && it.approvedBy == device.id }
                                .map { it.name },
                            createdAt = device.createdAt,
                        )
                    },
            )
        }
}
