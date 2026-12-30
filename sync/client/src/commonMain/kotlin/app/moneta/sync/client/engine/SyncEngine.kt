package app.moneta.sync.client.engine

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.UpdateGate
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.CreateFamilyRequest
import app.moneta.sync.protocol.api.CreateInviteResponse
import app.moneta.sync.protocol.api.DeviceDto
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.JoinRequest
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.api.ReportLinkResponse
import app.moneta.sync.protocol.api.ReportLoginApproveRequest
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginInspectResponse
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** What the device knows about its sync. */
sealed interface SyncStatus {
    data object NotConnected : SyncStatus

    data class Connected(
        val familyName: String?,
        val role: Role?,
        val deviceId: String,
        val lastSyncAt: Long?,
        val pending: Long,
        val running: Boolean,
        val problem: SyncProblem?,
        val rejected: Long,
    ) : SyncStatus

    /** The owner revoked this device (or it left): data stays for reading, edits are not sent anymore. */
    data object Revoked : SyncStatus

    /** The server speaks another protocol version: the app needs an update. */
    data object Outdated : SyncStatus
}

/** Outcome of one sync cycle: [ok] is `false` when it stopped on a problem; [received] — pulled records that changed a local row. */
data class SyncResult(val ok: Boolean, val received: Int)

sealed interface SyncProblem {
    /** No answer from the server: retried on the next cycle. */
    data class Network(val message: String?) : SyncProblem

    /** The server answered with an error. */
    data class Server(val status: Int, val error: String?) : SyncProblem

    /** Pulled records that could not be written locally. */
    data class Skipped(val count: Int, val sample: String) : SyncProblem

    /** An unexpected local error (broken row, database): the cycle stopped, the next one retries. */
    data class Failure(val message: String?) : SyncProblem
}

/** Receiver of server rates (S7); implemented over `core:rates`. */
fun interface ServerRatesSink {
    suspend fun accept(response: RatesResponse)
}

/**
 * Sync client of `protocol.md` §6: family lifecycle (create, join, invite, revoke, leave) and the sync cycle
 * capture → pull → apply → push → pull. All operations are serialized by one lock.
 */
class SyncEngine(
    private val database: MonetaDatabase,
    private val driver: SqlDriver,
    private val api: SyncApi,
    private val tokens: SyncTokenStore,
    private val clock: Clock,
    private val dispatcher: CoroutineDispatcher,
    private val newId: () -> String = { Uuid.random().toString() },
    private val vacuumMinFreeBytes: Long = DEFAULT_VACUUM_MIN_FREE_BYTES,
    private val updateGate: UpdateGate = UpdateGate.None,
    private val lock: Mutex = processLock,
) {
    private val q = database.syncQueries
    private val store = SyncStore(q)
    private val local = SyncLocal(q)
    private var stamps: Stamps? = null

    /** The tabs of a browser are one device with a database each: the stamps of each page load carry a node of its own. */
    private var tabNode: String? = null

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.NotConnected)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val _family = MutableStateFlow<FamilyResponse?>(null)

    /** Members and devices as of the last successful `GET /v1/family`. */
    val family: StateFlow<FamilyResponse?> = _family.asStateFlow()

    private var problem: SyncProblem? = null

    /** In memory only: an updated app must try again instead of staying stopped. */
    private var outdated = false
    private var running = false
    private var serverTime: Long? = null
    private var compactionFailed = false

    /** What the store answered. With a [failure] the token may well be there, so the device stays in its family. */
    private class StoredToken(val value: String?, val failure: String? = null) {
        val mayExist: Boolean get() = value != null || failure != null
    }

    private suspend fun readToken(): StoredToken = try {
        StoredToken(tokens.read())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        StoredToken(null, e.message ?: e::class.simpleName ?: "Token")
    }

    /** Reads the stored state; call once at start. */
    suspend fun load() = lock.withLock {
        db { _family.value = local.familyJson?.let { runCatching { SyncJson.decodeFromString(FamilyResponse.serializer(), it) }.getOrNull() } }
        publish()
    }

    /** The Keychain of iOS outlives the app: the token of a deleted installation belongs to no family of this database. */
    suspend fun forgetOrphanToken() = lock.withLock { if (db { local.familyId == null }) tokens.clear() }

    suspend fun serverUrl(): String? = db { local.serverUrl }

    suspend fun isActive(): Boolean = db { local.familyId != null && local.state == null } && readToken().mayExist

    /** Owner path (S2, S6): creates the family on the server and stages the whole local database for upload. */
    suspend fun createFamily(server: String, bootstrapSecret: String, familyName: String, memberName: String, deviceName: String) {
        lock.withLock {
            val url = normalize(server)
            val author = db { local.authorId }
            val session = api.createFamily(url, bootstrapSecret, CreateFamilyRequest(familyName, memberName, deviceName, author))
            tokens.save(session.token)
            db {
                adopt(url, session)
                if (author != null && author != session.memberId) reassignAuthor(author, session.memberId)
                val s = stamps()
                replica(s).stageEverything(session.deviceId)
                local.appliedFieldsRevision = FieldRevisions.CURRENT
                local.repairLeft = emptySet()
                saveHlc(s)
            }
            problem = null
            publish()
        }
        sync()
    }

    /**
     * Member path (decision 5a): joins by invite code and replaces the local data with the family's.
     * The caller has warned the user that the local database is wiped. [onPulled] gets the number of records received so far.
     */
    suspend fun join(server: String, code: String, memberName: String, deviceName: String, onPulled: (Int) -> Unit = {}) {
        lock.withLock {
            val url = normalize(server)
            val session = api.join(url, JoinRequest(code, memberName, deviceName))
            tokens.save(session.token)
            db {
                wipe()
                adopt(url, session)
                local.appliedFieldsRevision = FieldRevisions.CURRENT
                local.repairLeft = emptySet()
            }
            problem = null
            publish()
        }
        syncOnce(onPulled)
    }

    /**
     * Web tab: becomes the device of an approved web sign-in and pulls the whole family into the (empty, in-memory)
     * database. [onPulled] gets the number of records received so far. Every page load goes through here.
     */
    suspend fun signIn(server: String, session: SessionResponse, onPulled: (Int) -> Unit = {}): SyncResult {
        lock.withLock {
            tokens.save(session.token)
            db {
                wipe()
                adopt(normalize(server), session)
                tabNode = session.deviceId + "-" + newId().filter { it != '-' }.take(TAB_NODE_LENGTH)
                local.appliedFieldsRevision = FieldRevisions.CURRENT
                local.repairLeft = emptySet()
            }
            problem = null
            outdated = false
            publish()
        }
        return syncOnce(onPulled)
    }

    /** Web tab signs out (left or revoked): forgets the token, the family and all its data. */
    suspend fun signOut() = lock.withLock {
        tokens.clear()
        db {
            wipe()
            local.clearFamily()
        }
        _family.value = null
        problem = null
        publish()
    }

    suspend fun createInvite(): CreateInviteResponse = authorized { url, token -> api.createInvite(url, token) }

    /** One-time link to the bug-report form signed by this device; `null` outside a family. */
    suspend fun reportLink(): ReportLinkResponse? =
        if (isActive()) authorized { url, token -> api.reportLink(url, token) } else null

    /** Confirms a sign-in to the bug-report site by the code it shows; `false` — no such live request. */
    suspend fun approveReportLogin(code: String): Boolean = try {
        authorized { url, token -> api.approveReportLogin(url, token, ReportLoginApproveRequest(code)) }
        true
    } catch (e: SyncApiException) {
        if (e.status != 404) throw e
        false
    }

    /** The browser asking to sign in to the web version by [code]; `null` — no such live request. */
    suspend fun inspectWebLogin(code: String): WebLoginInspectResponse? = try {
        authorized { url, token -> api.inspectWebLogin(url, token, WebLoginCodeRequest(code)) }
    } catch (e: SyncApiException) {
        if (e.status != 404) throw e
        null
    }

    /** Lets the browser that shows [code] in as a device of this member; `false` — no such live request. */
    suspend fun approveWebLogin(code: String): Boolean = try {
        authorized { url, token -> api.approveWebLogin(url, token, WebLoginCodeRequest(code)) }
        true
    } catch (e: SyncApiException) {
        if (e.status != 404) throw e
        false
    }

    /** «Member (device)» as the server signs reports of this device; `null` outside a family. */
    suspend fun reporterName(): String? = currentDevice()?.let { (member, device) -> "${member.name} (${device.name})" }

    /** The member of this device; `null` outside a family. */
    suspend fun memberName(): String? = currentDevice()?.first?.name

    private suspend fun currentDevice(): Pair<MemberDto, DeviceDto>? {
        if (!isActive()) return null
        val family = _family.value ?: run {
            refreshFamily()
            _family.value
        } ?: return null
        val device = family.devices.firstOrNull { it.id == family.currentDeviceId } ?: return null
        val member = family.members.firstOrNull { it.id == device.memberId } ?: return null
        return member to device
    }

    /** Owner revokes any device of the family. */
    suspend fun revokeDevice(deviceId: String) {
        authorized { url, token -> api.revokeDevice(url, token, deviceId) }
        refreshFamily()
    }

    /** Leaves the family: the server forgets this device, local data stays and is not synced anymore. */
    suspend fun leave() = lock.withLock {
        val own = db { local.deviceId } ?: return@withLock
        authorized(locked = true) { url, token -> api.revokeDevice(url, token, own) }
        forget()
    }

    /** Forgets the family locally (after leaving or after a revocation the user acknowledged). */
    suspend fun disconnect() = lock.withLock { forget() }

    private suspend fun forget() {
        tokens.clear()
        db {
            store.clearAll()
            local.clearFamily()
        }
        _family.value = null
        problem = null
        publish()
    }

    suspend fun refreshFamily() {
        val family = authorized { url, token -> api.family(url, token) }
        db { local.familyJson = SyncJson.encodeToString(FamilyResponse.serializer(), family) }
        _family.value = family
        publish()
    }

    /**
     * Local edits not on the server yet, read right now: the status counts them only after the next capture. Synchronous for
     * the browser's «leave the page?», where the in-memory database is read on the page's only thread.
     */
    fun hasUnsentChanges(): Boolean =
        local.familyId != null && q.countOutboxPending().executeAsOne() + q.countUnsyncedChanges().executeAsOne() > 0

    /** Whether edits live only here: not sent yet or rejected by the server. Synchronous for the same reason. */
    fun closingLosesChanges(): Boolean = changesOnlyHere() > 0

    /** How many edits a closed tab would lose. */
    fun changesOnlyHere(): Long = if (local.familyId == null) {
        0
    } else {
        q.countOutboxPending().executeAsOne() + q.countUnsyncedChanges().executeAsOne() + q.countOutboxRejected().executeAsOne()
    }

    /** Captures local edits into the outbox; cheap, called after local changes. */
    suspend fun capture() = lock.withLock {
        if (!db { local.familyId != null && local.state == null }) return@withLock
        db {
            val s = stamps()
            replica(s).capture()
            saveHlc(s)
        }
        publish()
    }

    /** One sync cycle; returns `false` when it stopped on a problem. Never throws for server or network errors. */
    suspend fun sync(): Boolean = syncOnce().ok

    /** [sync] with the number of records received from the family. */
    suspend fun syncOnce(onPulled: (Int) -> Unit = {}): SyncResult = lock.withLock { cycle(onPulled) }

    /** One small request for news; the whole cycle only when there are some, there is something to send or a problem to clear. */
    suspend fun poll(): SyncResult = lock.withLock { if (nothingNew()) SyncResult(ok = true, received = 0) else cycle() }

    private suspend fun nothingNew(): Boolean {
        val url = db { local.serverUrl }
        val token = readToken().value
        val calm = db { local.familyId != null && local.state == null && local.pullScope == PULL_SCOPE && !hasUnsentChanges() }
        if (url == null || token == null || !calm || problem != null || outdated || updateGate.blocksSync()) return false
        val page = try {
            api.pull(url, token, db { local.cursor }, 1)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The cycle meets the same failure and reports it.
            return false
        }
        if (page.records.isNotEmpty()) return false
        db { local.lastSyncAt = clock.now().toEpochMilliseconds() }
        publish()
        return true
    }

    private suspend fun cycle(onPulled: (Int) -> Unit = {}): SyncResult {
        val url = db { local.serverUrl }
        val stored = readToken()
        val token = stored.value
        if (url == null || token == null || !db { local.familyId != null && local.state == null } || updateGate.blocksSync()) {
            stored.failure?.let { problem = SyncProblem.Failure(it) }
            publish()
            return SyncResult(ok = false, received = 0)
        }
        running = true
        publish()
        return try {
            // Edits not captured yet get stamps near their time, before this cycle's server time enters the clock.
            db {
                val s = stamps()
                replica(s).capture()
                saveHlc(s)
            }
            var received = pullAndApply(url, token, onPulled)
            push(url, token)
            received += pullAndApply(url, token)
            if (db { replica(stamps()).hasKeysToGiveUp() }) {
                push(url, token)
                received += pullAndApply(url, token)
            }
            runCatching { refreshFamilyLocked(url, token) }
            db { local.lastSyncAt = clock.now().toEpochMilliseconds() }
            compact()
            if (problem !is SyncProblem.Skipped) problem = null
            outdated = false
            SyncResult(ok = true, received = received)
        } catch (e: SyncApiException) {
            handle(e)
            SyncResult(ok = false, received = 0)
        } catch (e: app.moneta.sync.client.api.SyncNetworkException) {
            problem = SyncProblem.Network(e.message)
            SyncResult(ok = false, received = 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = SyncProblem.Failure(e.message ?: e::class.simpleName)
            SyncResult(ok = false, received = 0)
        } finally {
            running = false
            publish()
        }
    }

    /** Best effort, outside any transaction and off the main thread; a failure stops further attempts in this process. */
    private suspend fun compact() = withContext(dispatcher) {
        if (compactionFailed) return@withContext
        try {
            DatabaseCompaction(driver, vacuumMinFreeBytes).compactIfNeeded()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failing VACUUM would rewrite the whole file every cycle: not before the process restarts.
            compactionFailed = true
        }
    }

    /** Server rates (S7) into [sink]; `false` — not in a family or the server is unreachable. */
    suspend fun syncRates(sink: ServerRatesSink): Boolean = lock.withLock {
        val url = db { local.serverUrl }
        val token = readToken().value
        if (url == null || token == null || !db { local.familyId != null && local.state == null }) return@withLock false
        try {
            var after = db { local.ratesCursor }
            val official = mutableListOf<app.moneta.sync.protocol.api.OfficialRateDto>()
            val bank = mutableListOf<app.moneta.sync.protocol.api.BankRateDto>()
            do {
                val page = api.rates(url, token, after, SyncLimits.PULL_DEFAULT_LIMIT)
                official += page.official
                bank += page.bank
                after = page.after
            } while (page.hasMore)
            sink.accept(RatesResponse(official, bank, after, false))
            db { local.ratesCursor = after }
            true
        } catch (e: SyncApiException) {
            handle(e)
            false
        } catch (_: app.moneta.sync.client.api.SyncNetworkException) {
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun replica(stamps: Stamps) = Replica(q, driver, store, stamps, local.appliedFieldsRevision, newId)

    private suspend fun pullAndApply(url: String, token: String, onPulled: (Int) -> Unit = {}): Int {
        var after = db {
            // Protocol §6.9: records of types this version skipped earlier are only seen again from the start.
            if (local.pullScope != PULL_SCOPE) {
                local.cursor = 0
                local.pullScope = PULL_SCOPE
            }
            local.cursor
        }
        var pulled = 0
        do {
            val page = api.pull(url, token, after, SyncLimits.PULL_DEFAULT_LIMIT)
            pulled += page.records.size
            onPulled(pulled)
            db {
                store.addInbox(page.records)
                local.cursor = page.after
            }
            after = page.after
            serverTime = page.serverTime
            db { stamps().receive(Hlc(page.serverTime.coerceAtLeast(0), 0, "server")) }
        } while (page.hasMore)
        val result = db {
            val s = stamps()
            val left = local.repairLeft
            val repair = if (left?.isEmpty() == true) null else Repair(local.deviceId.orEmpty(), left)
            val applied = replica(s).applyInbox(local.memberId.orEmpty(), clock.now().toEpochMilliseconds(), repair)
            if (repair != null) local.repairLeft = repair.left(applied.skipped)
            val revision = local.appliedFieldsRevision
            if (revision < FieldRevisions.CURRENT && applied.skipped.none { FieldRevisions.hasFields(it.type) }) {
                replica(s).restagePending(revision)
                local.appliedFieldsRevision = FieldRevisions.CURRENT
            }
            saveHlc(s)
            applied
        }
        val skipped = result.skipped
        // The inbox keeps unwritable records and every apply goes over them again: no skipped ones means none are left.
        if (skipped.isNotEmpty()) {
            problem = SyncProblem.Skipped(skipped.size, skipped.first().let { "${it.type} ${it.id}: ${it.reason}" })
        } else if (problem is SyncProblem.Skipped) {
            problem = null
        }
        return result.changed
    }

    private suspend fun push(url: String, token: String) {
        val records = db {
            val s = stamps()
            replica(s).capture()
            saveHlc(s)
            replica(s).pushBatch(serverTime).also { serverTime?.let(::returnFromFuture) }
        }
        var size = SyncLimits.PUSH_MAX_RECORDS
        var offset = 0
        while (offset < records.size) {
            val batch = records.subList(offset, minOf(records.size, offset + size))
            val response = try {
                api.push(url, token, PushRequest(batch))
            } catch (e: SyncApiException) {
                if (e.status == 413 && size > 1) {
                    size /= 2
                    continue
                }
                throw e
            }
            db {
                stamps().receive(Hlc(response.serverTime.coerceAtLeast(0), 0, "server"))
                replica(stamps()).acknowledge(batch, response.rejected.map { it.type to it.id }.toSet())
            }
            offset += batch.size
        }
    }

    private suspend fun refreshFamilyLocked(url: String, token: String) {
        val family = api.family(url, token)
        db { local.familyJson = SyncJson.encodeToString(FamilyResponse.serializer(), family) }
        _family.value = family
    }

    private suspend fun <T> authorized(locked: Boolean = false, block: suspend (String, String) -> T): T {
        val url = db { local.serverUrl } ?: error("No sync server")
        val token = tokens.read() ?: error("Not in a family")
        return try {
            block(url, token)
        } catch (e: SyncApiException) {
            if (e.status == 401 || e.status == 426) {
                if (locked) handle(e) else lock.withLock { handle(e) }
            }
            throw e
        }
    }

    private suspend fun handle(e: SyncApiException) {
        when {
            e.status == 401 -> {
                db { local.state = REVOKED }
                try {
                    tokens.clear()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The server has already refused this token: a stored one is useless.
                }
            }
            e.status == 426 -> {
                outdated = true
                updateGate.onServerOutdated()
            }
            else -> problem = SyncProblem.Server(e.status, e.error)
        }
        publish()
    }

    /** Inside a transaction: the session becomes this device's sync identity. */
    private fun adopt(url: String, session: SessionResponse) {
        store.clearAll()
        local.clearFamily()
        local.serverUrl = url
        local.familyId = session.familyId
        local.deviceId = session.deviceId
        local.memberId = session.memberId
        local.role = session.role.name
        local.authorId = session.memberId
        local.lastHlc = null
        stamps = null
        tabNode = null
        _family.value = null
    }

    /** Clean slate before joining: user data goes, the system category and the rate caches stay. */
    private fun wipe() {
        q.wipeOperationTags()
        q.wipeRecurringOccurrences()
        q.wipeOperations()
        q.wipeRecurringOperations()
        q.wipeGoalMoves()
        q.wipeSavingsGoals()
        q.wipeBudgetAllocations()
        q.wipeCategoryGoals()
        q.wipeManualExchangeRates()
        q.wipeSettings()
        q.wipeHiddenPatterns()
        q.wipeTags()
        q.wipePayees()
        q.wipeAccounts()
        q.wipeCategories()
        q.wipeChangeLog()
        store.clearAll()
    }

    /** Inside a transaction. Takes the stored last stamp every time: another engine of the process (the worker) may have moved it. */
    private fun stamps(): Stamps {
        val s = stamps ?: Stamps(tabNode ?: local.deviceId ?: "local") { clock.now().toEpochMilliseconds() }.also { stamps = it }
        storedHlc()?.let(s::receive)
        return s
    }

    private fun storedHlc(): Hlc? = local.lastHlc?.let { runCatching { Hlc.parse(it) }.getOrNull() }

    /** Inside a transaction; never moves the stored stamp back. */
    private fun saveHlc(s: Stamps) {
        val last = s.last ?: return
        val stored = storedHlc()
        if (stored == null || last > stored) local.lastHlc = last.toString()
    }

    /**
     * Inside a transaction, after the outbox is aligned: one edit made with the clock a year ahead would otherwise keep every
     * later one in that year, and an old edit would win over newer ones of the family.
     */
    private fun returnFromFuture(serverTime: Long) {
        if (storedHlc()?.isAheadOf(serverTime) != true) return
        stamps = null
        local.lastHlc = Hlc(serverTime, 0, "server").toString()
    }

    private fun reassignAuthor(old: String, new: String) {
        q.reassignAuthorAccount(new, old)
        q.reassignAuthorCategory(new, old)
        q.reassignAuthorPayee(new, old)
        q.reassignAuthorTag(new, old)
        q.reassignAuthorOperation(new, old)
        q.reassignAuthorRecurringOperation(new, old)
        q.reassignAuthorRecurringOccurrence(new, old)
        q.reassignAuthorBudgetAllocation(new, old)
        q.reassignAuthorCategoryGoal(new, old)
        q.reassignAuthorExchangeRate(new, old)
        q.reassignAuthorSetting(new, old)
        q.reassignAuthorHiddenRecurringPattern(new, old)
        q.reassignAuthorSavingsGoal(new, old)
        q.reassignAuthorGoalMove(new, old)
    }

    private suspend fun publish() {
        val snapshot = db {
            Snapshot(local.familyId, local.state, local.role, local.deviceId, local.lastSyncAt,
                q.countOutboxPending().executeAsOne() + if (local.familyId != null) q.countUnsyncedChanges().executeAsOne() else 0,
                q.countOutboxRejected().executeAsOne())
        }
        val hasToken = readToken().mayExist
        _status.update {
            when {
                outdated -> SyncStatus.Outdated
                snapshot.state == REVOKED -> SyncStatus.Revoked
                snapshot.familyId == null || !hasToken -> SyncStatus.NotConnected
                else -> SyncStatus.Connected(
                    familyName = _family.value?.name,
                    role = snapshot.role?.let { r -> Role.entries.firstOrNull { it.name == r } },
                    deviceId = snapshot.deviceId.orEmpty(),
                    lastSyncAt = snapshot.lastSyncAt,
                    pending = snapshot.pending,
                    running = running,
                    problem = problem,
                    rejected = snapshot.rejected,
                )
            }
        }
    }

    private class Snapshot(
        val familyId: String?, val state: String?, val role: String?, val deviceId: String?, val lastSyncAt: Long?,
        val pending: Long, val rejected: Long,
    )

    private suspend fun <T> db(block: () -> T): T = withContext(dispatcher) { database.transactionWithResult { block() } }

    private fun normalize(server: String): String = server.trim().trimEnd('/')

    internal companion object {
        /** One sync at a time per process: the UI engine and a WorkManager worker may both exist. */
        val processLock = Mutex()
        const val REVOKED = "REVOKED"
        private const val TAB_NODE_LENGTH = 8
        const val DEFAULT_VACUUM_MIN_FREE_BYTES = 4L * 1024 * 1024
        val PULL_SCOPE = "${SyncLimits.PROTOCOL_VERSION}:" + app.moneta.sync.protocol.merge.EntityType.entries.joinToString(",") { it.name } +
            // The last part is a repair: what the server silently refused from versions up to 1.3.1 is found by a full load.
            ":s1:f${FieldRevisions.CURRENT}"
    }
}
