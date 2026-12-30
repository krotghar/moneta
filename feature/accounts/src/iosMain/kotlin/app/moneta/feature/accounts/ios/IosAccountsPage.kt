package app.moneta.feature.accounts.ios

import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.model.account.AccountId
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** A screen or a sheet of «Счета» for the native shell. */
abstract class IosAccountsPage internal constructor(sheet: Boolean) : IosScreen() {
    @Composable
    internal abstract fun Content()

    override val controller: UIViewController by lazy { content(sheet) { Content() } }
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
    fun showForm(form: IosFormBar)
    fun openDate(request: IosDateRequest)
    fun showMessage(text: String)

    /** Saved, or there is nothing to show any more. */
    fun close()
}

internal fun accountId(text: String) = AccountId(Uuid.parse(text))
