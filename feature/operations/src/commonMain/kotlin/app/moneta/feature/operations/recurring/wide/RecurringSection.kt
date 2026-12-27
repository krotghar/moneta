package app.moneta.feature.operations.recurring.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtSectionEmpty
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.table.MtCellScope
import app.moneta.core.designsystem.table.MtRowKind
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.ExtendedColors
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.recurring.RecurringListState
import app.moneta.feature.operations.recurring.RecurringListViewModel
import app.moneta.feature.operations.recurring.logic.MonthlyLoad
import app.moneta.feature.operations.recurring.logic.RecurringListUi
import app.moneta.feature.operations.recurring.logic.RecurringRowUi
import app.moneta.feature.operations.recurring.logic.UpcomingUi
import org.koin.compose.viewmodel.koinViewModel

private const val NEW_CARD = "new"
private const val START_CARD = "start"
private const val FINISHED_GROUP = "finished"
private const val WAITS_NOTE = "Сами не проводятся: ждут «Провести» в операциях."
private const val EMPTY_TITLE = "Регулярных пока нет"
private const val EMPTY_TEXT = "Аренда, подписки, зарплата — заведите один раз, и они будут ждать в операциях подтверждения."

/**
 * Recurring rules of a wide window: the table and the card of a rule. [start] — a form asked for from elsewhere: the card
 * opens on it, and [onStartClosed] goes back once it is done with.
 */
@Composable
fun RecurringSection(header: MtSectionHeaderSlot, start: RecurringFormRoute? = null, onStartClosed: () -> Unit = {}) {
    val list = koinViewModel<RecurringListViewModel>()
    val state by list.state.collectAsState()
    LaunchedEffect(list) { list.wantUpcoming() }
    val load by koinViewModel<MonthlyLoadViewModel>().state.collectAsState()
    val card = rememberMtCardState(rememberSaveable { mutableStateOf(START_CARD.takeIf { start != null }) })
    val ready = (state as? RecurringListState.Ready)?.list
    val table = rememberMtTableState<String>()
    val guard = LocalLeaveGuard.current
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true

    if (start != null) {
        LaunchedEffect(card.shown) { if (card.shown == null) onStartClosed() }
    }

    // The rule of the card, to close it once the family has deleted it.
    val shownRule = when (card.shown) {
        null, NEW_CARD -> null
        START_CARD -> start?.recurringId
        else -> card.shown
    }
    var listed by remember(shownRule) { mutableStateOf(false) }
    LaunchedEffect(ready, shownRule) {
        if (ready == null || shownRule == null) return@LaunchedEffect
        if ((ready.active + ready.finished).any { it.key == shownRule }) {
            listed = true
            table.select(shownRule)
        } else if (listed) {
            card.replace(null)
        }
    }
    // «Остаться» leaves the cursor on the row that was not opened.
    LaunchedEffect(guard?.asking) { if (guard?.asking == false && shownRule != null) table.select(shownRule) }

    MtCardLayout(
        state = card,
        main = {
            Column(Modifier.fillMaxSize()) {
                header { WideButton("Регулярная", { card.show(NEW_CARD) }, icon = "add") }
                if (ready == null) return@Column
                if (ready.isEmpty) {
                    MtSectionEmpty(MtIcons.PLANNED, EMPTY_TITLE, EMPTY_TEXT) {
                        WideButton("Новая регулярная", { card.show(NEW_CARD) }, icon = "add")
                    }
                } else {
                    LoadLine(load)
                    RulesTable(ready, table, onCurrent = { if (!overlays && it != FINISHED_GROUP) card.show(it) }, onClick = card::show)
                }
            }
        },
        card = { item ->
            val route = when (item) {
                NEW_CARD -> RecurringFormRoute()
                START_CARD -> start ?: RecurringFormRoute()
                else -> RecurringFormRoute(recurringId = item)
            }
            RuleFormCard(
                route = route,
                onSaved = { id -> card.replace(if (item == START_CARD) null else id.value.toString()) },
                onClosed = { card.replace(null) },
            )
        },
        empty = { ready?.let { Upcoming(it.upcoming) } },
    )
}

private val RecurringRowUi.key: String get() = id.value.toString()

/** «Обязательных трат около **12 000 ֏** в месяц.»; without a total only the second sentence. */
@Composable
private fun LoadLine(load: MonthlyLoad?) {
    val total = load?.total?.takeIf { it.amountMinor != 0L }
    val text = if (total == null) {
        WAITS_NOTE
    } else {
        val skipped = if (load.skipped) ", без учёта валют без курса" else ""
        "Обязательных трат около ${formatAmount(total, AmountSign.None, wholeUnits = true)} в месяц$skipped. $WAITS_NOTE"
    }
    Text(
        withCurrencyGlyphs(text),
        Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp),
        style = MonetaTheme.typography.bodyMedium,
        color = MonetaTheme.colors.onSurfaceVariant,
    )
}

private sealed interface RuleLine {
    val key: String

    class Rule(val row: RecurringRowUi, val finished: Boolean) : RuleLine {
        override val key: String get() = row.key
    }

    class Finished(val count: Int) : RuleLine {
        override val key: String get() = FINISHED_GROUP
    }
}

@Composable
private fun RulesTable(
    list: RecurringListUi,
    table: MtTableState<String>,
    onCurrent: (String) -> Unit,
    onClick: (String) -> Unit,
) {
    val lines = remember(list) {
        buildList {
            list.active.forEach { add(RuleLine.Rule(it, finished = false)) }
            if (list.finished.isNotEmpty()) {
                add(RuleLine.Finished(list.finished.size))
                list.finished.forEach { add(RuleLine.Rule(it, finished = true)) }
            }
        }
    }
    val size = LocalWindowLayout.current.size ?: WideSize.Compact
    val colors = MonetaTheme.extendedColors
    val columns = remember(size, colors) { ruleColumns(withAccount = size > WideSize.Medium, colors) }
    MtTable(
        rows = lines,
        key = { it.key },
        columns = columns,
        state = table,
        rowDescription = { it.description() },
        kind = { if (it is RuleLine.Finished) MtRowKind.Group else MtRowKind.Row },
        onCurrent = onCurrent,
        onHit = { if (it.key != FINISHED_GROUP) onClick(it.key) },
    )
}

private fun RuleLine.description(): String = when (this) {
    is RuleLine.Finished -> "Завершённые · $count"
    is RuleLine.Rule -> listOf(row.title, row.schedule, row.account, row.next, row.amountText()).joinToString(", ")
}

private fun RecurringRowUi.amountText(): String = formatAmount(amount, sign(amountKind))

private fun sign(kind: AmountKind): AmountSign = when (kind) {
    AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
    AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
    else -> AmountSign.None
}

private fun ruleColumns(withAccount: Boolean, colors: ExtendedColors): List<MtTableColumn<RuleLine>> {
    fun column(
        key: String,
        title: String,
        min: Dp,
        weight: Float = 0f,
        end: Boolean = false,
        draw: MtCellScope.(RecurringRowUi, Boolean) -> Unit,
    ) = MtTableColumn<RuleLine>(key, title, min, weight, end) { line ->
        if (line is RuleLine.Rule) draw(line.row, line.finished)
    }
    return listOfNotNull(
        MtTableColumn<RuleLine>("payment", "Платёж", 150.dp, 1.2f) { line ->
            when (line) {
                is RuleLine.Finished -> text("Завершённые · ${line.count}", muted)
                is RuleLine.Rule -> {
                    when (val avatar = line.row.avatar) {
                        // A dimmed rule has its icon without the circle of the category.
                        is OperationAvatar.Category ->
                            if (line.finished) icon(avatar.icon, muted, 22.dp) else avatar(avatar.icon, colors.category(avatar.color))
                        OperationAvatar.Transfer -> icon(MtIcons.TRANSFER, muted)
                    }
                    text(line.row.title, if (line.finished) muted else content)
                }
            }
        },
        column("schedule", "Когда", 146.dp, 1f) { row, _ -> text(row.schedule, muted) },
        column("account", "Счёт", 130.dp) { row, _ -> text(row.account, muted) }.takeIf { withAccount },
        column("next", "Следующий", 104.dp) { row, finished ->
            text(row.next, if (row.overdue) colors.planned else if (finished) muted else content)
        },
        column("amount", "Сумма", 110.dp, end = true) { row, finished ->
            val color = when {
                finished || row.amountKind == AmountKind.Transfer -> muted
                row.amountKind == AmountKind.Income -> colors.amountIncome
                else -> content
            }
            text(row.amountText(), color)
        },
    )
}

/** What stands in the card while no rule is chosen. */
@Composable
private fun Upcoming(upcoming: List<UpcomingUi>) {
    if (upcoming.isEmpty()) return
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Ближайшие", style = MonetaTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.onSurface)
        upcoming.forEach { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val style = MonetaTheme.typography.bodyMedium
                Text(RuDates.dayMonthShort(item.date), Modifier.width(56.dp), style = style, color = colors.onSurfaceVariant, maxLines = 1)
                Text(item.title, Modifier.weight(1f), style = style, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    withCurrencyGlyphs(formatAmount(item.amount, sign(item.amountKind))),
                    style = style.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}
