package app.moneta.feature.accounts.ios

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.model.account.AccountId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** A screen or a sheet of «Счета» for the native shell: the Compose content under a native scroll and its view models. */
abstract class IosAccountsPage internal constructor(private val sheet: Boolean) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store = ViewModelStore()

    val link = ScrollLink()

    internal fun <T : ViewModel> keep(key: String, model: T): T = model.also { store.put(key, it) }

    @Composable
    internal abstract fun Content()

    @OptIn(ExperimentalComposeUiApi::class)
    val controller: UIViewController by lazy {
        ComposeUIViewController(configure = { opaque = false; onFocusBehavior = OnFocusBehavior.DoNothing }) {
            IosTheme(sheet) { Content() }
        }
    }

    /** The page has been left for good. */
    fun dispose() {
        scope.cancel()
        store.clear()
    }
}

/** The state of the native bar of a sheet with a form. */
data class IosFormBar(
    val title: String,
    val canSave: Boolean,
    /** Something typed would be lost: the sheet asks before it closes. */
    val edited: Boolean,
    /** A write is under way: the sheet must stay until it ends. */
    val saving: Boolean,
)

/** A date of a form for the system calendar. */
class IosDateRequest(
    val title: String,
    val year: Int,
    val month: Int,
    val day: Int,
    /** The first day offered, ISO; `null` — any. */
    val from: String?,
    /** The button that leaves the form without a date; `null` — a date is required. */
    val clearLabel: String?,
    /** `null` — [clearLabel] was chosen. */
    val onPick: (IosDay?) -> Unit,
)

class IosDay(val year: Int, val month: Int, val day: Int)

/** What the sheets with a form ask of the native shell. */
interface IosFormNavigator {
    fun showBar(bar: IosFormBar)
    fun openDate(request: IosDateRequest)
    fun showMessage(text: String)

    /** Saved, or there is nothing to show any more. */
    fun close()
}

internal fun accountId(text: String) = AccountId(Uuid.parse(text))
