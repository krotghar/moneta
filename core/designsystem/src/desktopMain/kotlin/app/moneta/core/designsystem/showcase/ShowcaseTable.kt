package app.moneta.core.designsystem.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.shortcutOf
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.table.MtCellEdit
import app.moneta.core.designsystem.table.MtEntryLine
import app.moneta.core.designsystem.table.MtLineField
import app.moneta.core.designsystem.table.MtRowKind
import app.moneta.core.designsystem.table.MtSort
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.designsystem.table.mtCheckColumn
import app.moneta.core.designsystem.table.rememberMtLineState
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.TagColor
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money

private class SampleRow(
    val id: String,
    val date: String,
    val payee: String,
    val icon: String,
    val color: CategoryColor,
    val category: String,
    val note: String,
    val tag: String?,
    val sum: Long,
    val group: Boolean = false,
)

private val icons = listOf("shopping_cart", "restaurant", "home", "bolt", "wifi", "pool", "key", "pets")
private val payees = listOf("Лавка у дома", "Кофейня", "Арендодатель", "Электросеть", "Провайдер", "Бассейн на соседней улице с очень длинным названием")

private fun sample(count: Int): List<SampleRow> = List(count) { i ->
    if (i % 9 == 0) {
        SampleRow("g$i", "", "Группа ${i / 9 + 1}", "folder", CategoryColor.entries[6], "", "", null, 120_000L + i * 731, group = true)
    } else {
        val c = (i * 7) % icons.size
        SampleRow(
            "r$i", "${1 + i % 28} дек", payees[(i * 5) % payees.size], icons[c], CategoryColor.entries[c], "Категория ${c + 1}",
            if (i % 3 == 0) "комментарий к операции номер $i" else "", if (i % 4 == 2) "ai" else null, 500L + (i * 1777L) % 90_000,
        )
    }
}

private fun amount(value: Long) = formatAmount(Money(-value * 100, CurrencyCode("AMD")), AmountSign.Auto)

/** The table of the wide layout with groups, tags, edit in place and a stand-in for the menu. */
@Composable
internal fun TableShowcase(state: MtTableState<String> = rememberMtTableState(), count: Int = 5_000) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val names = remember { mutableStateMapOf<String, String>() }
    val sums = remember { mutableStateMapOf<String, Long>() }
    val deleted = remember { mutableStateListOf<String>() }
    var sort by remember { mutableStateOf<MtSort?>(null) }
    var menu by remember { mutableStateOf<Pair<Offset, String>?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val all = remember(count) { sample(count) }
    val rows = remember(all, sort, deleted.size) {
        val kept = all.filter { it.id !in deleted }
        sort?.let { s -> if (s.descending) kept.sortedByDescending { it.sum } else kept.sortedBy { it.sum } } ?: kept
    }
    val columns = remember(colors, extended) {
        listOf(
            mtCheckColumn<SampleRow>(colors.primary),
            MtTableColumn("date", "Дата", 60.dp) { text(it.date, muted) },
            MtTableColumn("payee", "Получатель", 130.dp, 1.1f, hint = { it.payee }, edit = { row ->
                MtCellEdit(names[row.id] ?: row.payee, "Получатель", { names[row.id] = it; true })
            }) { text(names[it.id] ?: it.payee) },
            MtTableColumn("category", "Категория", 150.dp, 1.2f, framed = { !it.group }) {
                if (!it.group) {
                    avatar(it.icon, extended.category(it.color))
                    text(it.category, highlight = "ия 3")
                }
            },
            MtTableColumn("note", "Комментарий", 90.dp, 0.9f) { row ->
                row.tag?.let { tag(it, extended.tag(TagColor.entries.first()), "smart_toy") }
                text(row.note, muted)
            },
            MtTableColumn("sum", "Сумма", 122.dp, end = true, sortable = true, edit = { row ->
                MtCellEdit(
                    (sums[row.id] ?: row.sum).toString(),
                    "Сумма",
                    { text -> text.toLongOrNull()?.let { sums[row.id] = it } != null },
                    keyboardType = KeyboardType.Decimal,
                    end = true,
                    arrowsMove = true,
                )
            }) { text(amount(sums[it.id] ?: it.sum)) },
            MtTableColumn("left", "Остаток", 110.dp, end = true) { row ->
                if (!row.group) {
                    pill(amount(row.sum), extended.budgetOkContainer, extended.onBudgetOkContainer)
                    part(24.dp) { drawRect(extended.chartExpense, Offset(it.left, it.center.y - 6.dp.toPx()), Size(it.width, 12.dp.toPx())) }
                }
            },
        )
    }
    val typed = remember { mutableStateMapOf<String, String>() }
    val lineState = rememberMtLineState(state)
    val line = remember(lineState) {
        fun field(key: String, title: String, end: Boolean = false, options: ((String) -> List<MtMenuEntry>)? = null) = MtLineField(
            key,
            edit = {
                MtCellEdit(typed[key].orEmpty(), title, { text ->
                    (!end || text.isEmpty() || text.toLongOrNull() != null).also { if (it) typed[key] = text }
                }, end = end)
            },
            options = options, free = true,
        ) { typed[key].orEmpty().let { if (it.isEmpty()) text(title, muted) else text(it) } }
        MtEntryLine(
            lineState,
            listOf(
                field("payee", "Кому или от кого", options = { payees.map { name -> MtMenuEntry.Item(name) { typed["payee"] = name } } }),
                field("note", "Комментарий"),
                field("sum", "Сумма, Enter", end = true),
            ),
            onEnter = {
                if (typed["sum"].isNullOrEmpty()) {
                    "sum"
                } else {
                    typed.clear()
                    "payee"
                }
            },
            onEscape = { if (!lineState.finish()) lineState.close() },
            hasText = { typed.values.any { it.isNotEmpty() } },
        )
    }
    Box(Modifier.fillMaxSize().background(colors.surface).onGloballyPositioned { origin = it.positionInWindow() }) {
        MtTable(
            rows, { it.id }, columns, state, { "${it.date}, ${it.payee}, ${amount(sums[it.id] ?: it.sum)}" },
            kind = { if (it.group) MtRowKind.Group else MtRowKind.Row },
            sort = sort, onSort = { sort = it }, line = line,
            onHit = { hit ->
                when {
                    hit.gesture == MtTableGesture.Menu -> menu = hit.at to hit.key
                    hit.gesture == MtTableGesture.DoubleClick && (hit.column == "sum" || hit.column == "payee") ->
                        state.edit(hit.key, hit.column)
                }
            },
            onKey = { event ->
                val pressed = shortcutOf(event)
                val current = state.current
                if (pressed?.key == Key.Enter && !pressed.command && current != null) {
                    state.edit(current, "sum")
                    true
                } else {
                    false
                }
            },
        )
        menu?.let { (at, id) ->
            val offset = with(LocalDensity.current) { DpOffset((at.x - origin.x).toDp(), (at.y - origin.y).toDp()) }
            Box {
                DropdownMenu(true, { menu = null }, offset = offset) {
                    DropdownMenuItem({ Text("Изменить сумму") }, { menu = null; state.edit(id, "sum") })
                    DropdownMenuItem({ Text("Убрать строку") }, { menu = null; deleted += id })
                }
            }
        }
    }
}
