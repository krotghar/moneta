package app.moneta.feature.reconcile.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.table.MtCellScope
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.theme.ExtendedColors
import app.moneta.feature.reconcile.logic.ReconcileTexts
import app.moneta.feature.reconcile.logic.WideAction
import app.moneta.feature.reconcile.logic.WideKind
import app.moneta.feature.reconcile.logic.WideRow
import app.moneta.feature.reconcile.logic.mainAction
import app.moneta.feature.reconcile.logic.menuActions
import app.moneta.feature.reconcile.logic.secondAction

internal object WideColumn {
    const val DATE = "date"
    const val NAME = "statement"
    const val AMOUNT = "amount"
    const val STATE = "state"
    const val APP = "app"
    const val APP_AMOUNT = "appAmount"
    const val MAIN = "main"
    const val SECOND = "second"
    const val MENU = "menu"

    /** A click on these acts: each action is a column of its own. */
    val actions = setOf(MAIN, SECOND, MENU)
}

/** How wide the columns are at least; [second] `null` — no column, its action is in the menu. */
internal class WideWidths(val date: Dp, val name: Dp, val amount: Dp, val main: Dp, val second: Dp?) {
    companion object {
        fun of(size: WideSize?): WideWidths = when (size) {
            WideSize.Medium -> WideWidths(60.dp, 90.dp, 100.dp, 164.dp, 112.dp)
            WideSize.Large, WideSize.ExtraLarge -> WideWidths(70.dp, 120.dp, 112.dp, 180.dp, 124.dp)
            else -> WideWidths(52.dp, 70.dp, 100.dp, 160.dp, null)
        }
    }
}

internal fun actionText(row: WideRow, action: WideAction): String = when (action) {
    WideAction.Fix -> ReconcileTexts.fix(row.fixText.orEmpty())
    WideAction.Add -> ReconcileTexts.ADD
    WideAction.Ignore -> ReconcileTexts.IGNORE
    WideAction.Keep -> ReconcileTexts.KEEP_SHORT
    WideAction.Delete -> ReconcileTexts.DELETE_SHORT
    is WideAction.Move -> ReconcileTexts.moveTo(action.target.name)
}

internal fun wideColumns(widths: WideWidths, accent: Color, colors: ExtendedColors): List<MtTableColumn<WideRow>> {
    val secondColumn = widths.second != null

    fun MtCellScope.none() = text(ReconcileTexts.NONE, muted)

    fun transferNote(row: WideRow) = ReconcileTexts.ONLY_THIS_SIDE.takeIf { row.onlyThisSide }

    return listOfNotNull(
        MtTableColumn(WideColumn.DATE, ReconcileTexts.COLUMN_DATE, widths.date) { row -> text(row.dateText, muted) },
        MtTableColumn(
            WideColumn.NAME, ReconcileTexts.COLUMN_STATEMENT, widths.name, 1f,
            hint = { row ->
                row.statement?.let { side -> listOfNotNull(side.name, side.hint.ifEmpty { null }, transferNote(row)).joinToString(" · ") }
            },
        ) { row -> row.statement?.let { text(it.name) } ?: none() },
        MtTableColumn(WideColumn.AMOUNT, ReconcileTexts.COLUMN_AMOUNT, widths.amount, end = true) { row ->
            row.statement?.let { text(it.amount) }
        },
        MtTableColumn(WideColumn.STATE, "", 22.dp) { row ->
            when (row.kind) {
                WideKind.Matched -> icon(if (row.app?.reconciled == true) "done_all" else "check", accent)
                WideKind.Similar -> icon("error", colors.budgetWarn)
                WideKind.OnlyStatement -> icon("add", colors.budgetWarn)
                WideKind.OnlyApp -> icon("question_mark", colors.budgetWarn)
            }
        },
        MtTableColumn(WideColumn.APP, ReconcileTexts.COLUMN_APP, widths.name, 1f, hint = { it.appHint }) { row ->
            val app = row.app
            if (app == null) {
                none()
            } else {
                text(app.title)
                text(app.subtitle, muted)
            }
        },
        MtTableColumn(WideColumn.APP_AMOUNT, ReconcileTexts.COLUMN_AMOUNT, widths.amount, end = true) { row ->
            row.app?.let { text(it.signedAmount, if (row.kind == WideKind.Similar) colors.budgetWarn else content) }
        },
        MtTableColumn(
            WideColumn.MAIN, "", widths.main,
            framed = { it.mainAction != null },
            hint = ::transferNote,
        ) { row -> row.mainAction?.let { text(actionText(row, it), accent) } },
        widths.second?.let { min ->
            MtTableColumn(WideColumn.SECOND, "", min, framed = { it.secondAction != null }) { row ->
                row.secondAction?.let { text(actionText(row, it), muted) }
            }
        },
        MtTableColumn(WideColumn.MENU, "", 24.dp, framed = { it.menuActions(secondColumn).isNotEmpty() }) { row ->
            if (row.menuActions(secondColumn).isNotEmpty()) icon("more_vert")
        },
    )
}
