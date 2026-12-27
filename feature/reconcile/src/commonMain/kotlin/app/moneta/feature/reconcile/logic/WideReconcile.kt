package app.moneta.feature.reconcile.logic

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementRow
import app.moneta.imports.statement.reconcile.Reconciliation
import kotlinx.datetime.LocalDate
import kotlin.math.abs

internal enum class WideKind { Similar, OnlyStatement, OnlyApp, Matched }

/** The left half of a row. [hint] is what the cell has no room for. */
internal data class StatementSide(
    val rowIndex: Int,
    val name: String,
    val amount: String,
    /** Without the sign, in the currency of the account. */
    val amountMinor: Long,
    val hint: String,
)

/** A line of the table: a statement row and an operation that stand against each other, or one of them alone. */
internal data class WideRow(
    val key: String,
    val kind: WideKind,
    val date: LocalDate,
    val dateText: String,
    val statement: StatementSide?,
    val operation: Operation?,
    val app: OperationUi?,
    val appHint: String? = null,
    /** Accounts «Перенести» offers for an operation the statement does not have. */
    val moveTargets: List<AccountChipUi> = emptyList(),
    /** A similar transfer between currencies: the other side stays. */
    val onlyThisSide: Boolean = false,
    /** The row amount on «Поправить», without the sign. */
    val fixText: String? = null,
)

/** The result of the wide screen: all rows, the matched ones too; [pending] are the matched operations without the mark. */
internal data class WideResultUi(
    val title: String,
    val summary: SummaryUi,
    val rows: List<WideRow>,
    val todo: Int,
    val all: Int,
    val pending: List<Operation>,
    val showMatched: Boolean,
) {
    val visible: List<WideRow> = if (showMatched) rows else rows.filter { it.kind != WideKind.Matched }
}

internal object WideReconcile {

    /** One table of one [reconciliation]: a similar pair is one row, its operation is not repeated on its own. */
    fun result(
        statement: Statement,
        account: Account,
        reconciliation: Reconciliation,
        appBalance: Money?,
        lookups: ReconcileLookups,
        showMatched: Boolean,
    ): WideResultUi {
        val ctx = ReconcileUiMapper.Context(account, lookups)

        fun side(row: StatementRow) = StatementSide(
            rowIndex = row.index,
            name = row.displayName,
            amount = formatAmount(row.amount, AmountSign.Explicit),
            amountMinor = abs(row.amount.amountMinor),
            hint = listOfNotNull(
                row.displayDetails.ifEmpty { null },
                row.takeIf { it.postingDate != it.operationDate }?.let { ReconcileTexts.posted(ctx.date(it.postingDate)) },
                ReconcileTexts.BANK_FEE.takeIf { row.isBankFee },
                ReconcileUiMapper.fxLine(row),
            ).joinToString(" · "),
        )

        fun paired(kind: WideKind, row: StatementRow, operation: Operation?): WideRow {
            val app = operation?.let { ctx.operation(it, ctx.place(it).orEmpty()) }
            val transfer = operation?.details as? OperationDetails.Transfer
            val onlyThisSide = kind == WideKind.Similar && transfer != null &&
                lookups.accountsById[transfer.fromAccountId]?.currency != lookups.accountsById[transfer.toAccountId]?.currency
            return WideRow(
                key = "row-${row.index}",
                kind = kind,
                date = row.operationDate,
                dateText = ctx.date(row.operationDate),
                statement = side(row),
                operation = operation,
                app = app,
                appHint = operation?.let { appHint(it, app, ctx) },
                onlyThisSide = onlyThisSide,
                fixText = if (kind == WideKind.Similar) {
                    formatAmount(Money(abs(row.amount.amountMinor), row.amount.currency), AmountSign.None)
                } else {
                    null
                },
            )
        }

        val suggested = reconciliation.missingInApp.mapNotNullTo(mutableSetOf()) { it.suggestion?.id }
        val rows = buildList {
            reconciliation.matched.forEach { add(paired(WideKind.Matched, it.row, it.operation)) }
            reconciliation.missingInApp.forEach {
                val kind = if (it.suggestion == null) WideKind.OnlyStatement else WideKind.Similar
                add(paired(kind, it.row, it.suggestion))
            }
            reconciliation.missingInStatement.filter { it.operation.id !in suggested }.forEach {
                val operation = it.operation
                val app = ctx.operation(operation, ctx.place(operation).orEmpty())
                add(
                    WideRow(
                        key = "operation-${operation.id.value}",
                        kind = WideKind.OnlyApp,
                        date = operation.date,
                        dateText = ctx.date(operation.date),
                        statement = null,
                        operation = operation,
                        app = app,
                        appHint = listOfNotNull(
                            appHint(operation, app, ctx),
                            ReconcileTexts.NOT_POSTED_YET.takeIf { _ -> it.endOfPeriod },
                        ).joinToString(" · "),
                        moveTargets = ReconcileUiMapper.moveTargets(operation, account, lookups),
                    ),
                )
            }
        }.sortedWith(compareByDescending<WideRow> { it.date }.thenBy { it.key })

        return WideResultUi(
            title = ReconcileUiMapper.periodText(statement.period, withYear = false),
            summary = ReconcileUiMapper.summary(statement, account.currency, appBalance, ctx),
            rows = rows,
            todo = rows.count { it.kind != WideKind.Matched },
            all = rows.size,
            pending = reconciliation.matched.filter { !it.operation.reconciled }.map { it.operation },
            showMatched = showMatched,
        )
    }

    private fun appHint(operation: Operation, app: OperationUi?, ctx: ReconcileUiMapper.Context): String = listOfNotNull(
        app?.title,
        ctx.place(operation),
        operation.comment?.ifEmpty { null },
        ctx.date(operation.date),
    ).joinToString(" · ")
}

/** What a button or a line of the menu of a row does. */
internal sealed interface WideAction {
    data object Fix : WideAction
    data object Add : WideAction
    data object Ignore : WideAction
    data object Keep : WideAction
    data object Delete : WideAction
    data class Move(val target: AccountChipUi) : WideAction
}

/** The first action of a row. */
internal val WideRow.mainAction: WideAction?
    get() = when (kind) {
        WideKind.Similar -> WideAction.Fix
        WideKind.OnlyStatement -> WideAction.Add
        WideKind.OnlyApp -> WideAction.Keep
        WideKind.Matched -> null
    }

/** The one with a column of its own only where there is room. */
internal val WideRow.secondAction: WideAction?
    get() = when (kind) {
        WideKind.OnlyStatement -> WideAction.Ignore
        WideKind.OnlyApp -> WideAction.Delete
        WideKind.Similar, WideKind.Matched -> null
    }

/** The lines of the menu; without the [secondColumn] its action is one of them. */
internal fun WideRow.menuActions(secondColumn: Boolean): List<WideAction> {
    val more = when (kind) {
        WideKind.Similar -> listOf(WideAction.Add, WideAction.Ignore)
        WideKind.OnlyApp -> moveTargets.map { WideAction.Move(it) }
        WideKind.OnlyStatement, WideKind.Matched -> emptyList()
    }
    return listOfNotNull(secondAction.takeIf { !secondColumn }) + more
}
