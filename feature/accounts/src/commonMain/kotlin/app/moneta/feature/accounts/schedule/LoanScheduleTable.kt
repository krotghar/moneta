package app.moneta.feature.accounts.schedule

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.accounts.card.LoanRowState

private val TABLE_MAX_WIDTH = 960.dp

private val numbers = listOf<Pair<String, (LoanFullRowUi) -> String>>(
    "Платёж" to { it.payment },
    "Проценты" to { it.interest },
    "Тело" to { it.principal },
    "Остаток" to { it.remaining },
)

/** The schedule on a wide window: a table of a readable width at the middle, opened just before the next payment. */
@Composable
internal fun LoanScheduleTable(schedule: LoanScheduleUi) {
    val table = rememberMtTableState<Int>()
    val rows = remember(schedule.rows) { schedule.rows.withIndex().toList() }
    val planned = MonetaTheme.extendedColors.planned
    val paid = MonetaTheme.extendedColors.amountIncome
    val columns = remember(planned, paid) {
        fun color(row: LoanFullRowUi, muted: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) =
            when (row.state) {
                LoanRowState.Paid -> muted
                LoanRowState.Next -> planned
                LoanRowState.Future -> content
            }
        listOf(
            MtTableColumn<IndexedValue<LoanFullRowUi>>("date", "Дата", min = 150.dp, weight = 0.8f) { (_, row) ->
                if (row.state == LoanRowState.Paid) icon("check", paid, 14.dp)
                if (row.state == LoanRowState.Next) icon("event_repeat", planned, 14.dp)
                text(row.date, color(row, muted, content))
            },
        ) + numbers.mapIndexed { index, (title, value) ->
            MtTableColumn<IndexedValue<LoanFullRowUi>>("n$index", title, min = 96.dp, weight = 1f, end = true) { (_, row) ->
                text(value(row), color(row, muted, content))
            }
        }
    }
    LaunchedEffect(table) {
        table.list.scrollToItem(schedule.firstVisible)
        table.focus()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        MtTable(
            rows = rows,
            key = { it.index },
            columns = columns,
            state = table,
            rowDescription = { (_, row) -> "${row.date}, ${row.payment}, ${row.remaining}" },
            modifier = Modifier.widthIn(max = TABLE_MAX_WIDTH).padding(horizontal = 16.dp),
        )
    }
}
