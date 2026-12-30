package app.moneta.feature.categories.ios

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosFormPage
import app.moneta.core.designsystem.ios.IosPageBar
import app.moneta.core.designsystem.ios.IosPageHost
import app.moneta.core.model.tag.TagId
import app.moneta.feature.categories.logic.DirectoryRow
import app.moneta.feature.categories.state.DirectoryViewModel
import app.moneta.feature.categories.state.TagEditorState
import app.moneta.feature.categories.state.TagEditorViewModel
import app.moneta.feature.categories.state.TagOutcome
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** A new tag or the tag [tagId]. */
class IosTagPage(koin: Koin, tagId: String?, host: IosPageHost) : IosFormPage(host) {
    private val id = tagId?.let { TagId(Uuid.parse(it)) }
    private val model: TagEditorViewModel = keep("tag", koin.get { parametersOf(id) })
    private val directory: DirectoryViewModel = keep("directory", koin.get())
    private var saving by mutableStateOf(false)

    /** As it stands in the field; the model gets it without the sign that is drawn before every tag. */
    private var typed by mutableStateOf<String?>(null)

    init {
        scope.launch { directory.messages.collect(host::showMessage) }
    }

    override fun save() {
        if (saving) return
        saving = true
        model.submit { outcome ->
            saving = false
            when (outcome) {
                is TagOutcome.Saved -> {
                    Haptics.success()
                    host.close()
                }
                is TagOutcome.Invalid -> host.showMessage(outcome.text)
                is TagOutcome.Failed -> host.showMessage(outcome.text)
            }
        }
    }

    private fun write(action: ((Boolean) -> Unit) -> Unit) {
        if (saving) return
        saving = true
        action { done ->
            saving = false
            if (done) host.close()
        }
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        val dirty by model.dirty.collectAsState()
        val usage by directory.state.collectAsState()
        if (state == TagEditorState.NotFound) LaunchedEffect(Unit) { host.close() }
        val name = (state as? TagEditorState.Ready)?.name ?: return@content
        val bar = IosPageBar(if (id == null) "Новая метка" else "Метка", canSave = name.isNotBlank(), edited = dirty, saving = saving)
        LaunchedEffect(bar) { host.showPageBar(bar) }
        val stored = usage.items.values.filterIsInstance<DirectoryRow.TagItem>().firstOrNull { it.tag.id == id }
        FormColumn(link) {
            FormGroup({
                FieldRow("Название", typed ?: name, {
                    typed = it
                    model.setName(it.trimStart('#'))
                }, takesFocus = id == null)
            })
            if (stored != null) {
                val hidden = stored.tag.archived
                FormGroup(
                    {
                        ActionRow(if (hidden) "Показать метку" else "Скрыть метку") {
                            leave(dirty) { write { directory.setTagHidden(stored.tag.id, !hidden, it) } }
                        }
                    },
                    if (stored.operationCount == 0) {
                        ({
                            ActionRow("Удалить", destructive = true) {
                                leave(dirty) { write { directory.deleteTag(stored.tag.id, it) } }
                            }
                        })
                    } else {
                        null
                    },
                )
            }
        }
    }
}
