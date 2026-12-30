package app.moneta.feature.sync.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.parseJoinLink
import app.moneta.core.model.common.parseWebLoginLink
import app.moneta.core.model.repository.AccountRepository
import app.moneta.feature.sync.CreateFamilyInput
import app.moneta.feature.sync.InviteUi
import app.moneta.feature.sync.JoinInput
import app.moneta.feature.sync.SyncForm
import app.moneta.feature.sync.SyncScreenState
import app.moneta.feature.sync.SyncUiState
import app.moneta.feature.sync.SyncViewModel
import app.moneta.feature.sync.defaultDeviceName
import app.moneta.feature.sync.formatInviteCode
import app.moneta.feature.sync.inviteExpiryText
import app.moneta.feature.sync.inviteLink
import app.moneta.feature.sync.inviteShareText
import app.moneta.feature.sync.leaveDialogTexts
import app.moneta.feature.sync.normalizeInviteCode
import app.moneta.feature.sync.rejectedText
import app.moneta.feature.sync.revokeText
import app.moneta.feature.sync.syncFailureText
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.koin.core.Koin
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController
import kotlin.time.Clock

private const val INVITE_CODE_LENGTH = 8
private const val STARTED_ALONE = "family.startedAlone"

enum class IosFamilyPlace { Outside, Inside, Revoked, Outdated }

/** What the native shell shows of the family; the texts are ready. */
class IosFamilyState internal constructor(
    val place: IosFamilyPlace,
    /** Nothing here yet: no family, no accounts, and «Начать без синхронизации» was not chosen. */
    val firstStart: Boolean,
    val joinOpen: Boolean,
    val createOpen: Boolean,
    val canSubmit: Boolean,
    val busy: Boolean,
    /** Records received while joining. */
    val received: Int,
    /** Why the last action failed, outside of the forms. */
    val error: String?,
    /** What is wrong with the synchronization; `null` — nothing. */
    val problem: String?,
    val invite: IosInvite?,
)

class IosInvite internal constructor(val code: String, val expires: String, val shareText: String)

/** A question the native shell asks before an action that cannot be taken back. */
class IosQuestion internal constructor(val title: String, val text: String, val confirm: String, val run: () -> Unit)

/** The text fields of joining and of creating a family. */
internal class FamilyFields(private val onChange: () -> Unit) {
    private var serverText by mutableStateOf("")
    private var codeText by mutableStateOf("")
    private var nameText by mutableStateOf("")
    private var secretText by mutableStateOf("")
    private var familyText by mutableStateOf("")

    var server: String
        get() = serverText
        set(value) { serverText = value; onChange() }
    var code: String
        get() = codeText
        set(value) { codeText = value; onChange() }
    var name: String
        get() = nameText
        set(value) { nameText = value; onChange() }
    var secret: String
        get() = secretText
        set(value) { secretText = value; onChange() }
    var family: String
        get() = familyText
        set(value) { familyText = value; onChange() }

    fun ready(form: SyncForm?): Boolean = when (form) {
        SyncForm.Join -> normalizeInviteCode(code).length == INVITE_CODE_LENGTH && server.isNotBlank() && name.isNotBlank()
        SyncForm.Create -> listOf(server, secret, family, name).all { it.isNotBlank() }
        null -> false
    }
}

/** The address as the engine wants it: a host typed without a scheme is on https. */
internal fun serverAddress(typed: String): String = typed.trim().let { if ("://" in it) it else "https://$it" }

/** The family for the native shell, over the model of the other platforms; lives as long as the app. */
class IosFamily(private val koin: Koin) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val engine: SyncEngine = koin.get()
    private val model: SyncViewModel = koin.get()
    private val defaults = NSUserDefaults.standardUserDefaults
    private val startedAlone = MutableStateFlow(defaults.boolForKey(STARTED_ALONE))
    private val loaded = MutableStateFlow(false)
    private val typed = MutableStateFlow(0)
    private val fields = FamilyFields { typed.value++ }

    init {
        scope.launch {
            try {
                engine.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The work of the app loads it again and reports.
            }
            loaded.value = true
            forgetUndoOfOtherFamily()
        }
        scope.launch {
            model.state.map { it.form to it.joinPrefill }.distinctUntilChanged().collect { (form, link) ->
                if (form != SyncForm.Join) return@collect
                fields.server = link?.server ?: model.state.value.savedServerUrl.orEmpty()
                fields.code = link?.code?.let(::formatInviteCode).orEmpty()
            }
        }
    }

    /** «Вернуть» must not touch the data of a family the phone has left or changed. */
    private suspend fun forgetUndoOfOtherFamily() {
        val undo = koin.get<UndoHistory>()
        engine.status.filter { it != SyncStatus.Outdated }.map { (it as? SyncStatus.Connected)?.deviceId }.distinctUntilChanged().drop(1).collect { undo.clear() }
    }

    /** Calls [onChange] with every new state, from the moment the stored one is read. */
    fun observe(onChange: (IosFamilyState) -> Unit) {
        val empty = koin.get<AccountRepository>().observeAccounts(includeArchived = true).map { it.isEmpty() }.distinctUntilChanged()
        scope.launch {
            combine(combine(model.state, typed, ::Pair), engine.status, empty, startedAlone, loaded) { (state, _), status, noAccounts, alone, ready ->
                if (ready) shown(state, status, firstStart = noAccounts && !alone) else null
            }.collect { state -> state?.let(onChange) }
        }
    }

    private fun shown(state: SyncUiState, status: SyncStatus, firstStart: Boolean): IosFamilyState {
        val place = when (status) {
            SyncStatus.NotConnected -> IosFamilyPlace.Outside
            SyncStatus.Revoked -> IosFamilyPlace.Revoked
            SyncStatus.Outdated -> IosFamilyPlace.Outdated
            is SyncStatus.Connected -> IosFamilyPlace.Inside
        }
        return IosFamilyState(
            place = place,
            firstStart = firstStart && place == IosFamilyPlace.Outside,
            joinOpen = state.form == SyncForm.Join,
            createOpen = state.form == SyncForm.Create,
            canSubmit = !state.busy && fields.ready(state.form),
            busy = state.busy,
            received = state.received ?: 0,
            error = state.error.takeIf { state.form == null },
            problem = problem(status),
            invite = state.invite?.let(::invite),
        )
    }

    private fun invite(invite: InviteUi): IosInvite {
        val now = Clock.System.now()
        val zone = TimeZone.currentSystemDefault()
        return IosInvite(
            code = formatInviteCode(invite.code),
            expires = inviteExpiryText(invite.expiresAt, now, zone),
            shareText = inviteShareText(invite.code, sharedLink(invite), invite.expiresAt, now, zone),
        )
    }

    /** `true` — [url] is an invitation, and the form opens on it; a phone already in a family ignores it. */
    fun openLink(url: String): Boolean {
        val link = parseJoinLink(url) ?: return false
        koin.get<JoinLinkInbox>().offer(link)
        return true
    }

    fun openJoin() = model.openForm(SyncForm.Join)

    fun openCreate() = model.openForm(SyncForm.Create)

    fun closeForm() = model.closeForm()

    fun startAlone() {
        defaults.setBool(true, STARTED_ALONE)
        startedAlone.value = true
    }

    /** [create] — the form the user sees and agreed to: a link may have changed it a moment ago, and joining replaces the data. */
    fun submit(create: Boolean) {
        val device = defaultDeviceName()
        val form = model.state.value.form
        if (create != (form == SyncForm.Create)) return
        when (form) {
            SyncForm.Join -> model.join(JoinInput(serverAddress(fields.server), fields.code, fields.name, device))
            SyncForm.Create -> model.createFamily(CreateFamilyInput(serverAddress(fields.server), fields.secret, fields.family, fields.name, device))
            null -> Unit
        }
    }

    fun sync() = model.sync()

    fun createInvite() = model.createInvite()

    fun dismissInvite() = model.dismissInvite()

    fun clearError() = model.clearError()

    /** The form of joining or of creating, whichever is open. */
    fun form(): IosScreen = FamilyScreen(sheet = true) { link -> FamilyForm(link, model, fields) }

    /** «Синхронизация»; [ask] — a question before leaving and revoking. */
    fun syncScreen(ask: (IosQuestion) -> Unit): IosScreen {
        model.onOpen()
        return FamilyScreen(sheet = false) { link ->
            FamilyContent(
                link = link,
                model = model,
                onLeave = { ask(leaveQuestion()) },
                onRevoke = { device -> ask(IosQuestion("Отозвать доступ?", revokeText(device), "Отозвать") { model.revoke(device.id) }) },
            )
        }
    }

    /** The sheet of «Войти в веб-версию» and of «Подключить Claude или Gemini». */
    fun signIn(kind: IosSignInKind, onScan: (() -> Unit)?, onClose: () -> Unit): IosSignIn = IosSignIn(kind, koin.get(), koin.get(), onScan, onClose)

    /** The code of a sign-in to the web version from its QR or link; `null` — [text] is something else. */
    fun webLoginCode(text: String): String? = parseWebLoginLink(text)

    private fun leaveQuestion(): IosQuestion {
        val connected = model.state.value.screen as? SyncScreenState.Connected
        val own = connected?.members?.flatMap { it.devices }?.firstOrNull { it.isCurrent }
        val texts = leaveDialogTexts(tab = false, pending = connected?.pending ?: 0, assistants = own?.assistants.orEmpty())
        return IosQuestion(texts.title, texts.text, texts.confirm, model::leave)
    }
}

private class FamilyScreen(sheet: Boolean, content: @Composable (ScrollLink) -> Unit) : IosScreen() {
    override val controller: UIViewController = content(sheet) { content(link) }
}

/**
 * This app knows no server but that of the family. One at `sync.<domain>` has the site with the page of invitations beside it: its link
 * is seen by messengers as a link, `moneta://` is not.
 */
internal fun sharedLink(invite: InviteUi): String {
    val server = parseJoinLink(invite.link)?.server ?: return invite.link
    return inviteLink(server, invite.code, ourServer = server)
}

/** What the red cloud says; `null` — no cloud. */
internal fun problem(status: SyncStatus): String? = when (status) {
    SyncStatus.NotConnected, SyncStatus.Outdated -> null
    SyncStatus.Revoked -> syncFailureText(status)
    is SyncStatus.Connected -> when {
        status.problem != null -> syncFailureText(status)
        status.rejected > 0 -> rejectedText(status.rejected)
        else -> null
    }
}
