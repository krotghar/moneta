package app.moneta.feature.accounts.list

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.MtTableHit
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.model.account.AccountId
import app.moneta.feature.accounts.logic.AccountsTableRow
import app.moneta.feature.accounts.logic.TableFold
import app.moneta.feature.accounts.logic.accountRowKey
import app.moneta.feature.accounts.logic.personRowPrefix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The menu of an account row, at [anchor] in window pixels. */
internal class AccountMenu(val accountId: AccountId, val anchor: Rect)

/** What the card shows of this row. */
internal fun AccountsTableRow.detail(): AccountsDetail? = when (this) {
    is AccountsTableRow.Account -> AccountsDetail.Card(item.id.value.toString())
    is AccountsTableRow.Person -> AccountsDetail.Person(debt.payeeId.value.toString())
    is AccountsTableRow.Group -> null
}

/** The row the card is about; [current] stays when it is one of the person's rows. */
internal fun rowKeyOf(detail: AccountsDetail?, rows: List<AccountsTableRow>, current: String?): String? {
    if (detail == null) return null
    detail.accountId?.let { return accountRowKey(it) }
    val prefix = personRowPrefix((detail as? AccountsDetail.Person)?.payeeId ?: return null)
    return current?.takeIf { it.startsWith(prefix) } ?: rows.firstOrNull { it.key.startsWith(prefix) }?.key
}

/** The actions of the accounts table, shared by its rows, menu and keys. */
@Stable
internal class AccountsHost(
    val card: MtCardState<AccountsDetail>,
    val table: MtTableState<String>,
    private val guard: MtLeaveGuard?,
    private val scope: CoroutineScope,
) {
    var menu by mutableStateOf<AccountMenu?>(null)

    /** The card lies over the table: only a click opens it. */
    var cardOverlays: Boolean = false

    /** The time in which a second click makes a double one. */
    var doubleClickMillis: Long = 300

    var rows: List<AccountsTableRow> = emptyList()
    var openOperations: (AccountId) -> Unit = {}
    var onFold: (TableFold) -> Unit = {}

    /** The clicked row, whose card has not taken the place of the card [over] yet. */
    private class Opening(val detail: AccountsDetail, val over: AccountsDetail?, val job: Job)

    /** On [cardOverlays] the card waits for [doubleClickMillis]: opened at once, it would lie under the second click. */
    private var opening: Opening? = null

    private val awaited: AccountsDetail? get() = opening?.takeIf { it.over == card.shown && it.job.isActive }?.detail

    private fun openCard(detail: AccountsDetail) {
        val over = card.shown
        opening = Opening(detail, over, scope.launch {
            delay(doubleClickMillis)
            if (card.shown == over) card.show(detail)
        })
    }

    fun cancelOpening() {
        opening?.job?.cancel()
        opening = null
    }

    private fun row(key: String?): AccountsTableRow? = rows.firstOrNull { it.key == key }

    /** The card and the current row are about one record. Over the table a closed card stays closed. */
    fun onCurrent(key: String) {
        cancelOpening()
        val detail = row(key)?.detail() ?: return
        if (!cardOverlays || card.shown != null) card.show(detail)
    }

    fun onHit(hit: MtTableHit<String>) {
        val row = row(hit.key) ?: return
        cancelOpening()
        if (row is AccountsTableRow.Group) {
            if (hit.gesture != MtTableGesture.Menu) row.fold?.let { onFold(it) }
            return
        }
        val detail = row.detail() ?: return
        when (hit.gesture) {
            MtTableGesture.Menu -> if (row is AccountsTableRow.Account) menu = AccountMenu(row.item.id, Rect(hit.at, hit.at))
            MtTableGesture.Click -> if (cardOverlays) openCard(detail) else card.show(detail)
            // A move to another card waits for the answer about typed text: nothing else may open meanwhile.
            MtTableGesture.DoubleClick -> when {
                guard?.asking == true -> Unit
                row is AccountsTableRow.Account -> openOperations(row.item.id)
                else -> card.show(detail)
            }
        }
    }

    fun onTableKey(event: KeyEvent): Boolean {
        if (event.key == Key.Escape) cancelOpening()
        return false
    }

    fun edit(accountId: AccountId) {
        cancelOpening()
        card.show(AccountsDetail.Edit(accountId.value.toString()))
    }

    /** «E»: the account just clicked, else the one the card shows, else without a card the current row. */
    fun onShortcut(shortcut: MtShortcut): Boolean {
        if (shortcut != MtShortcut(Key.E) || guard?.formOpen == true || menu != null) return false
        val shown = awaited ?: card.shown
        val accountId = when (shown) {
            null -> (row(table.current) as? AccountsTableRow.Account)?.item?.id?.value?.toString()
            is AccountsDetail.Card, is AccountsDetail.Goal -> shown.accountId
            else -> null
        } ?: return false
        cancelOpening()
        card.show(AccountsDetail.Edit(accountId))
        return true
    }
}
