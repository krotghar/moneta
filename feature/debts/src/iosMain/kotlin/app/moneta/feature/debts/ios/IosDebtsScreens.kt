package app.moneta.feature.debts.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.GroupNote
import app.moneta.core.designsystem.ios.IosHero
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LetterAvatar
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.debts.list.DebtsUiState
import app.moneta.feature.debts.list.DebtsViewModel
import app.moneta.feature.debts.person.DebtPersonUiState
import app.moneta.feature.debts.person.DebtPersonViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** A screen of the debts for the native shell: the Compose content under a native scroll and its view models. */
abstract class IosDebtsPage internal constructor() {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store = ViewModelStore()

    val link = ScrollLink()

    internal fun <T : ViewModel> keep(key: String, model: T): T = model.also { store.put(key, it) }

    @Composable
    internal abstract fun Content()

    @OptIn(ExperimentalComposeUiApi::class)
    val controller: UIViewController by lazy {
        ComposeUIViewController(configure = { opaque = false; onFocusBehavior = OnFocusBehavior.DoNothing }) { IosTheme { Content() } }
    }

    /** The screen has been left for good. */
    fun dispose() {
        scope.cancel()
        store.clear()
    }
}

/** «Долги»: who owes the user, whom the user owes, who is settled. */
class IosDebtsScreen(koin: Koin, private val openPerson: (id: String) -> Unit) : IosDebtsPage() {
    private val model: DebtsViewModel = keep("debts", koin.get())

    @Composable
    override fun Content() {
        val state by model.state.collectAsState()
        val content = state as? DebtsUiState.Content ?: return
        val rows = remember(content) { iosDebts(content) }
        LinkedList(link, rows) {
            items(rows, key = { it.key }, contentType = { it::class }) { item ->
                when (item) {
                    is IosDebtsItem.Header -> GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
                    is IosDebtsItem.Person -> IosListRow(
                        item.place, item.name, { openPerson(item.id.value.toString()) }, subtitle = item.subtitle, amount = item.amount, second = item.converted, chevron = true,
                    ) { LetterAvatar(item.initial, item.color) }
                    is IosDebtsItem.Note -> GroupNote(item.text, color = IosTheme.colors.orange)
                    IosDebtsItem.Empty -> EmptyNote("person.2.fill", "Долгов нет")
                }
            }
        }
    }
}

/** What the card of a person asks of the native shell. */
interface IosPersonNavigator {
    fun showTitle(name: String)

    /** The form of a debt with this person; [kind] is a name of `DebtEntryKind`. */
    fun newDebt(personId: String, kind: String)
    fun openOperation(id: String)
    fun deleteOperation(id: String)
    fun showMessage(text: String)

    /** The person is gone. */
    fun close()
}

/** A person: what is owed, the three operations with it and the history. */
class IosPersonScreen(koin: Koin, private val personId: String, private val navigator: IosPersonNavigator) : IosDebtsPage() {
    private val id = PayeeId(Uuid.parse(personId))
    private val model: DebtPersonViewModel = keep("person", koin.get { parametersOf(id) })

    /** It knows the rates: the debt in the main currency is the one of the list. */
    private val everyone: DebtsViewModel = keep("debts", koin.get())

    init {
        scope.launch { model.messages.collect(navigator::showMessage) }
        scope.launch {
            model.state.first { state ->
                if (state is DebtPersonUiState.Content) navigator.showTitle(state.person.name)
                state == DebtPersonUiState.NotFound
            }
            navigator.close()
        }
    }

    /** The usual next operation: a return while something is owed. */
    val defaultKind: String get() = (model.state.value as? DebtPersonUiState.Content)?.person?.defaultKind ?: "GIVE"

    fun rename(name: String) = model.rename(name, undoable = true)

    fun delete() = model.delete(undoable = true)

    @Composable
    override fun Content() {
        val state by model.state.collectAsState()
        val list by everyone.state.collectAsState()
        val person = (state as? DebtPersonUiState.Content)?.person ?: return
        val rows = remember(person, list) { iosPerson(person, (list as? DebtsUiState.Content)?.content) }
        LinkedList(link, rows, menu = { (it as? IosPersonItem.Operation)?.let(::actions).orEmpty() }) {
            items(rows, key = { it.key }, contentType = { it::class }) { Item(it) }
        }
    }

    private fun actions(item: IosPersonItem.Operation): List<RowAction> {
        val operation = item.id.value.toString()
        return listOf(
            RowAction("Изменить", "pencil") { navigator.openOperation(operation) },
            RowAction("Удалить", "trash", destructive = true) { navigator.deleteOperation(operation) },
        )
    }

    @Composable
    private fun Item(item: IosPersonItem) {
        val colors = IosTheme.colors
        when (item) {
            is IosPersonItem.Balance -> IosHero(item.title, item.amount, notes = listOfNotNull(item.converted))
            is IosPersonItem.Settled -> IosHero("Рассчитались", item.amount, notes = listOfNotNull(item.note))
            is IosPersonItem.Buttons -> Buttons(item)
            is IosPersonItem.Header -> GroupHeader(item.title, item.end)
            is IosPersonItem.Operation -> IosListRow(
                item.place,
                item.title,
                { navigator.openOperation(item.id.value.toString()) },
                subtitle = item.subtitle,
                amount = item.amount,
                second = item.left,
                amountColor = if (item.income) colors.income else colors.label,
                actions = actions(item),
            )
        }
    }

    @Composable
    private fun Buttons(item: IosPersonItem.Buttons) {
        val button = @Composable { (title, kind): Pair<String, String>, modifier: Modifier ->
            CapsuleButton(title, { navigator.newDebt(personId, kind) }, modifier, wide = true)
        }
        val around = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        if (IosTheme.type.large) {
            Column(around, verticalArrangement = Arrangement.spacedBy(8.dp)) { item.kinds.forEach { button(it, Modifier.fillMaxWidth()) } }
        } else {
            Row(around, horizontalArrangement = Arrangement.spacedBy(8.dp)) { item.kinds.forEach { button(it, Modifier.weight(1f)) } }
        }
    }
}
