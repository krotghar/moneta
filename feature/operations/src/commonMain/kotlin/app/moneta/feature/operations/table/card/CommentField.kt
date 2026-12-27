package app.moneta.feature.operations.table.card

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtTypedText
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.logic.FieldEdit

/** What is typed into the comment of [id]; [write] goes to that operation wherever the card is by then. */
@Stable
private class CommentDraft(private val id: OperationId, comment: String, private val host: TableHost) {
    var text by mutableStateOf(comment)
    var focused by mutableStateOf(false)
        private set

    /** The comment the operation has now; a text that differs from it is not saved. */
    private var stored = comment

    /** On its way to the database. */
    private var writing: String? = null
    private var escapeTaken = false

    /** The operation has another comment now: shown unless something else is typed over it. */
    fun follow(comment: String) {
        if (text == stored || text.trim() == comment) text = comment
        stored = comment
    }

    fun onFocus(now: Boolean) {
        if (focused && !now) write()
        focused = now
    }

    val typed: Boolean get() = text != stored

    /** After a failure the text still differs from [stored], so it is written with the next occasion. */
    fun write() {
        val typed = text
        if (typed == stored || typed == writing) return
        writing = typed
        host.edits.apply(id, FieldEdit.SetComment(typed)).invokeOnCompletion { if (writing == typed) writing = null }
    }

    /** The first Esc takes the typing back, the next one closes the card. */
    fun onEscape(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown) {
            escapeTaken = text != stored
            text = stored
            return escapeTaken
        }
        return escapeTaken.also { escapeTaken = false }
    }
}

@Composable
internal fun CommentField(id: OperationId, comment: String, host: TableHost, asked: Boolean) {
    val colors = MonetaTheme.colors
    val draft = remember { CommentDraft(id, comment, host) }
    val requester = remember { FocusRequester() }
    LaunchedEffect(comment) { draft.follow(comment) }
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        host.commentAsked = null
        requester.requestFocus()
    }
    DisposableEffect(draft) { onDispose { draft.write() } }
    MtTypedText { draft.typed }

    fun done() {
        draft.write()
        host.table.focus()
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(denseHeight(30.dp))
            .background(colors.surfaceContainerLowest, FieldShape)
            .border(if (draft.focused) 2.dp else 1.dp, if (draft.focused) colors.primary else colors.outlineVariant, FieldShape)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (draft.text.isEmpty()) CardText("Добавить", color = colors.onSurfaceVariant)
        BasicTextField(
            value = draft.text,
            onValueChange = { draft.text = it },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(requester)
                .onFocusChanged { draft.onFocus(it.isFocused) }
                .onPreviewKeyEvent { event ->
                    when (event.key) {
                        Key.Escape -> draft.onEscape(event)
                        Key.Enter, Key.NumPadEnter -> {
                            if (event.type == KeyEventType.KeyDown) done()
                            true
                        }
                        else -> false
                    }
                }
                .semantics { contentDescription = "Комментарий операции" },
            singleLine = true,
            textStyle = cardTextStyle().copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
    }
}
