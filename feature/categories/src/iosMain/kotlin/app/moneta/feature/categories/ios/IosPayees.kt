package app.moneta.feature.categories.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosFormPage
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosPageBar
import app.moneta.core.designsystem.ios.IosPageHost
import app.moneta.core.designsystem.ios.IosPageQuestion
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.logic.PayeesList
import app.moneta.feature.categories.state.DirectoryEdits
import app.moneta.feature.categories.state.PayeeNameViewModel
import app.moneta.feature.categories.state.PayeeTableViewModel
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** What the list of payees asks of the native shell; the ids are UUID strings. */
interface IosPayeesNavigator {
    fun openPayee(id: String)

    /** The list to choose whom to merge with. */
    fun mergePayee(id: String)

    fun showMessage(text: String)
}

private sealed interface PayeeItem : LinkedItem {
    data class Row(val row: PayeeRowUi, val place: RowPlace) : PayeeItem {
        override val key = row.id.value.toString()
        override val height = 52f
    }

    data class Empty(val symbol: String, val title: String) : PayeeItem {
        override val key = "empty"
        override val height = 380f
    }

    data object End : PayeeItem {
        override val key = "end"
        override val height = 24f
    }
}

/** «Получатели», the frequent ones first. The search field is native. */
class IosPayeesScreen(koin: Koin, private val navigator: IosPayeesNavigator) : IosScreen() {
    private val model: PayeeTableViewModel = keep("payees", koin.get())

    init {
        scope.launch { model.messages.collect(navigator::showMessage) }
        scope.launch { koin.get<DirectoryEdits>().notices.collect(navigator::showMessage) }
    }

    fun search(text: String) = model.setQuery(text)

    private fun menu(row: PayeeRowUi): List<RowAction> = listOfNotNull(
        RowAction("Изменить", "pencil") { navigator.openPayee(row.id.value.toString()) },
        RowAction("Объединить с…", "arrow.triangle.merge") { navigator.mergePayee(row.id.value.toString()) }.takeIf { model.state.value.all.size > 1 },
        RowAction("Удалить", "trash", destructive = true) { model.delete(row.id) }.takeIf { row.deletable },
    )

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        if (state.isLoading) return@content
        val empty = if (state.query.isBlank()) PayeeItem.Empty("storefront.fill", "Получателей пока нет") else PayeeItem.Empty("magnifyingglass", "Ничего не найдено")
        PayeeList(link, state.rows, empty, ::menu) { navigator.openPayee(it.id.value.toString()) }
    }
}

@Composable
private fun PayeeList(link: ScrollLink, rows: List<PayeeRowUi>, empty: PayeeItem.Empty, menu: (PayeeRowUi) -> List<RowAction>, onClick: (PayeeRowUi) -> Unit) {
    val items = remember(rows, empty) { rows.mapIndexed { index, row -> PayeeItem.Row(row, RowPlace.of(index, rows.size)) }.ifEmpty { listOf(empty) } + PayeeItem.End }
    LinkedList(link, items, menu = { item -> (item as? PayeeItem.Row)?.let { menu(it.row) }.orEmpty() }) {
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is PayeeItem.Row -> IosListRow(
                    item.place,
                    item.row.name,
                    { onClick(item.row) },
                    amount = item.row.operationCount.takeIf { it > 0 }?.toString(),
                    amountColor = IosTheme.colors.secondary,
                    spokenAmount = item.row.operationCount.takeIf { it > 0 }?.let(::countText),
                    actions = menu(item.row),
                    sign = {
                        val visual = item.row.visual
                        RowAvatar(visual?.let { sfSymbolOf(it.icon) } ?: "storefront.fill", IosTheme.colors.category(visual?.color ?: CategoryColor.Graphite))
                    },
                )
                is PayeeItem.Empty -> EmptyNote(item.symbol, item.title)
                PayeeItem.End -> Box(Modifier.height(item.height.dp))
            }
        }
    }
}

/** A payee: the name, what refers to it, and what can be done. [onMerge] opens the list to merge with. */
class IosPayeePage(koin: Koin, payeeId: String, host: IosPageHost, private val onMerge: () -> Unit) : IosFormPage(host) {
    private val id = PayeeId(Uuid.parse(payeeId))
    private val name: PayeeNameViewModel = keep("name", koin.get { parametersOf(id) })
    private val table: PayeeTableViewModel = keep("payees", koin.get())
    private var saving by mutableStateOf(false)

    init {
        scope.launch {
            table.messages.collect {
                saving = false
                host.showMessage(it)
            }
        }
    }

    private fun delete() {
        saving = true
        table.delete(id, host::close)
    }

    private val stored: PayeeRowUi? get() = table.state.value.all.firstOrNull { it.id == id }

    override fun save() {
        val current = stored ?: return
        if (saving) return
        saving = true
        name.submit(current.name) { failure ->
            saving = false
            if (failure != null) {
                host.showMessage(failure)
            } else {
                Haptics.success()
                host.close()
            }
        }
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by table.state.collectAsState()
        if (state.isLoading) return@content
        val row = state.all.firstOrNull { it.id == id }
        if (row == null) {
            LaunchedEffect(Unit) { host.close() }
            return@content
        }
        val typed = name.typed ?: row.name
        val bar = IosPageBar("Получатель", canSave = typed.isNotBlank(), edited = typed.trim() != row.name, saving = saving)
        LaunchedEffect(bar) { host.showPageBar(bar) }
        FormColumn(link) {
            FormGroup({ FieldRow("Название", typed, { name.typed = it }) })
            FormGroup(
                if (row.operationCount > 0) ({ ValueRow("Операций", row.operationCount.toString()) }) else null,
                if (row.ruleCount > 0) ({ ValueRow("Регулярных платежей", row.ruleCount.toString()) }) else null,
                row.category?.let { category -> ({ ValueRow("Обычно", category) }) },
            )
            FormGroup(
                if (state.all.size > 1) ({ ActionRow("Объединить с…") { leave(bar.edited, onMerge) } }) else null,
                if (row.deletable) ({ ActionRow("Удалить", destructive = true) { leave(bar.edited, ::delete) } }) else null,
            )
        }
    }
}

/** «Объединить с…»: a touch chooses the payee that stays. */
class IosMergePage(koin: Koin, payeeId: String, host: IosPageHost) : IosFormPage(host) {
    private val id = PayeeId(Uuid.parse(payeeId))
    private val table: PayeeTableViewModel = keep("payees", koin.get())

    init {
        show(saving = false)
        scope.launch {
            table.messages.collect {
                show(saving = false)
                host.showMessage(it)
            }
        }
    }

    private fun show(saving: Boolean) = host.showPageBar(IosPageBar("Объединить с…", readOnly = true, saving = saving))

    override fun save() = Unit

    fun search(text: String) = table.setQuery(text)

    private fun choose(into: PayeeRowUi) {
        val from = table.state.value.all.firstOrNull { it.id == id } ?: return host.close()
        host.ask(
            IosPageQuestion(mergeQuestion(from, into), "Объединить", destructive = false, run = {
                show(saving = true)
                table.merge(listOf(id), into.id) {
                    Haptics.success()
                    host.close()
                }
            }),
        )
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by table.state.collectAsState()
        if (state.isLoading) return@content
        val rows = remember(state.rows) { state.rows.filter { it.id != id } }
        PayeeList(link, rows, PayeeItem.Empty("magnifyingglass", "Ничего не найдено"), { emptyList() }, ::choose)
    }
}

/** «Объединить „Yerevan City“ с „Ереван Сити“? Перейдут: 12 операций, 1 регулярный платёж.» */
internal fun mergeQuestion(from: PayeeRowUi, into: PayeeRowUi): String {
    val moved = listOfNotNull(
        countText(from.operationCount).takeIf { from.operationCount > 0 },
        PayeesList.rulesText(from.ruleCount).takeIf { from.ruleCount > 0 },
    )
    return "Объединить «${from.name}» с «${into.name}»?" + if (moved.isEmpty()) "" else " Перейдут: ${moved.joinToString(", ")}."
}
