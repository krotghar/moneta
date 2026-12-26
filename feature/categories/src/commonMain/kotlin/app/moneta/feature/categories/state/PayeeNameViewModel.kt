package app.moneta.feature.categories.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.categories.logic.CategoryMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What is typed in the card of a payee. */
class PayeeNameViewModel(private val edits: DirectoryEdits, private val id: PayeeId) : ViewModel() {
    /** `null` while the name is not touched: the field then follows the stored one. */
    var typed by mutableStateOf<String?>(null)

    private val writing = Mutex()

    /** Writes the typed name, if it differs from [current]; answers once with the text of the failure, or `null`. */
    fun submit(current: String, onResult: (String?) -> Unit) {
        viewModelScope.launch { onResult(writing.withLock { write(current) }) }
    }

    private suspend fun write(current: String): String? {
        val text = typed ?: return null
        val name = text.trim()
        if (name.isEmpty()) return CategoryMessages.ENTER_NAME
        return try {
            if (name != current) edits.renamePayee(id, name)
            if (typed == text) typed = null
            null
        } catch (error: DomainException) {
            CategoryMessages.renamePayee(error)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            CategoryMessages.NOT_SAVED
        }
    }
}
