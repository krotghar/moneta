package app.moneta.feature.sync.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.nativeKeyboard
import app.moneta.core.designsystem.mapping.SIGN_IN_CODE_LENGTH
import app.moneta.core.designsystem.mapping.SignInCheck
import app.moneta.core.designsystem.mapping.SignInDialogTexts
import app.moneta.core.designsystem.mapping.connectorCheck
import app.moneta.core.designsystem.mapping.connectorSignInTexts
import app.moneta.core.designsystem.mapping.linkCodeText
import app.moneta.core.designsystem.mapping.signInCode
import app.moneta.core.designsystem.mapping.webCheck
import app.moneta.core.designsystem.mapping.webSignInTexts
import app.moneta.core.model.common.ConnectorSignIn
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import platform.UIKit.UIViewController

enum class IosSignInKind(internal val texts: SignInDialogTexts) {
    Web(webSignInTexts),
    Assistant(connectorSignInTexts),
}

internal sealed interface SignInStage {
    data object Code : SignInStage

    data class Confirm(val found: SignInCheck.Found) : SignInStage

    data object Done : SignInStage
}

/** A code from another screen → what gets access → allowed. Nothing is allowed without the second step: a stranger may have sent the code. */
internal class SignInModel(
    private val scope: CoroutineScope,
    private val texts: SignInDialogTexts,
    private val inspect: suspend (String) -> SignInCheck,
    private val approve: suspend (String) -> SignInResult,
) {
    var code by mutableStateOf("")
        private set

    /** The code came from a QR or a link, not from the fingers of the user. */
    private var read = false

    /** Read while a request about another code runs: its turn comes with the answer. */
    private var waiting: String? = null
    var stage by mutableStateOf<SignInStage>(SignInStage.Code)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun type(input: String) {
        if (busy) return
        val typed = signInCode(input)
        if (typed == code) return
        code = typed
        read = false
        error = null
        if (code.length == SIGN_IN_CODE_LENGTH) next()
    }

    /** A [code] from a QR or a link is only filled in: allowing is still up to the user. The camera sees one QR many times. */
    fun offer(code: String) {
        if (busy) {
            waiting = code.takeIf { it != this.code }
            return
        }
        if (code == this.code && stage != SignInStage.Code) return
        this.code = code
        read = true
        stage = SignInStage.Code
        next()
    }

    fun next() = ask {
        when (val check = inspect(code)) {
            is SignInCheck.Found -> stage = SignInStage.Confirm(if (read) check.copy(warning = linkCodeText(code)) else check)
            is SignInCheck.Failed -> refuse(check.reason)
        }
    }

    fun allow() = ask {
        when (val result = approve(code)) {
            SignInResult.Approved -> stage = SignInStage.Done
            else -> refuse(result)
        }
    }

    private fun refuse(reason: SignInResult) {
        stage = SignInStage.Code
        error = texts.error(reason)
    }

    private fun ask(request: suspend () -> Unit) {
        if (busy || code.length != SIGN_IN_CODE_LENGTH) return
        busy = true
        error = null
        scope.launch {
            try {
                request()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                refuse(SignInResult.ServerError)
            } finally {
                busy = false
            }
            val next = waiting ?: return@launch
            waiting = null
            if (stage != SignInStage.Done) offer(next)
        }
    }
}

/** [onScan] — the button of the camera; `null` — there is none. */
class IosSignIn internal constructor(
    kind: IosSignInKind,
    web: WebSignIn,
    connector: ConnectorSignIn,
    onScan: (() -> Unit)?,
    onClose: () -> Unit,
) : IosScreen() {
    private val model = when (kind) {
        IosSignInKind.Web -> SignInModel(scope, kind.texts, { webCheck(web.inspect(it), web.memberName().orEmpty()) }, web::approve)
        IosSignInKind.Assistant ->
            SignInModel(scope, kind.texts, { connectorCheck(connector.inspect(it), connector.memberName().orEmpty()) }, connector::approve)
    }

    fun offer(code: String) = model.offer(code)

    override val controller: UIViewController = content(sheet = true) {
        LinkedColumn(link) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when (val stage = model.stage) {
                    SignInStage.Code -> CodeStage(model, kind.texts, onScan)
                    is SignInStage.Confirm -> ConfirmStage(stage.found, kind.texts, model, onClose)
                    SignInStage.Done -> DoneStage(kind.texts, onClose)
                }
            }
        }
    }
}

@Composable
private fun CodeStage(model: SignInModel, texts: SignInDialogTexts, onScan: (() -> Unit)?) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (model.code.isEmpty()) focus.requestFocus() }
    // One field under the cells: the cells only show what is typed.
    BasicTextField(
        // The cursor is always after the last letter: the code may have been filled in, and there is no text to touch.
        TextFieldValue(model.code, TextRange(model.code.length)),
        { model.type(it.text) },
        Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = texts.codePlaceholder },
        singleLine = true,
        keyboardOptions = nativeKeyboard(ImeAction.Done).merge(
            KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        ),
        keyboardActions = KeyboardActions(onDone = { model.next() }),
        decorationBox = { _ ->
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(SIGN_IN_CODE_LENGTH) { index -> CodeCell(model.code.getOrNull(index), current = index == model.code.length, Modifier.weight(1f)) }
            }
        },
    )
    val error = model.error
    val style = IosTheme.type.subheadline.copy(textAlign = TextAlign.Center)
    when {
        model.busy -> IosText("Проверяю код…", style, IosTheme.colors.secondary)
        error != null -> IosText(error, style, IosTheme.colors.red)
        else -> IosText(texts.codeText, style, IosTheme.colors.secondary)
    }
    if (onScan != null) CapsuleButton("Навести камеру", onScan, wide = true)
}

@Composable
private fun CodeCell(letter: Char?, current: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.background(IosTheme.colors.cell, shape).then(if (current) Modifier.border(2.dp, IosTheme.colors.tint, shape) else Modifier).heightIn(min = 56.dp),
        contentAlignment = Alignment.Center,
    ) { IosText(letter?.toString().orEmpty(), IosTheme.type.title3, IosTheme.colors.label, maxLines = 1) }
}

@Composable
private fun ConfirmStage(found: SignInCheck.Found, texts: SignInDialogTexts, model: SignInModel, onClose: () -> Unit) {
    IosText(texts.confirmTitle, IosTheme.type.title3, IosTheme.colors.label)
    found.warning?.let { IosText(it, IosTheme.type.body, IosTheme.colors.red, Modifier.fillMaxWidth()) }
    IosText(found.confirmText, IosTheme.type.body, IosTheme.colors.label, Modifier.fillMaxWidth())
    CapsuleButton(if (model.busy) "Подтверждаю…" else texts.confirmButton, model::allow, prominent = true, wide = true)
    CapsuleButton("Отмена", onClose, wide = true)
}

@Composable
private fun DoneStage(texts: SignInDialogTexts, onClose: () -> Unit) {
    MtIcon("check_circle", Modifier.padding(top = 40.dp), size = 64.dp, tint = IosTheme.colors.tint)
    IosText(texts.doneTitle, IosTheme.type.title3, IosTheme.colors.label)
    IosText(texts.doneText, IosTheme.type.body.copy(textAlign = TextAlign.Center), IosTheme.colors.secondary)
    CapsuleButton("Готово", onClose, prominent = true, wide = true)
}
