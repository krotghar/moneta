package app.moneta.imports.statement.reconcile

import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.imports.statement.model.StatementRow

data class MissingRow(val row: StatementRow, val suggestion: Operation?)

data class MissingOperation(
    val operation: Operation,
    /** Effect on the account: expenses and outgoing money are negative. */
    val signedAmount: Money,
    /** The operation is dated in the last days of the period, so the bank may not have booked it yet. */
    val endOfPeriod: Boolean,
    val suggestedRow: StatementRow?,
)

data class MatchedPair(val row: StatementRow, val operation: Operation)

data class Reconciliation(
    val missingInApp: List<MissingRow>,
    val missingInStatement: List<MissingOperation>,
    val matched: List<MatchedPair>,
    val missingInAppTotal: Money,
    val missingInStatementTotal: Money,
)
