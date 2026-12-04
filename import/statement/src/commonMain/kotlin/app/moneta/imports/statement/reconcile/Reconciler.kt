package app.moneta.imports.statement.reconcile

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementRow
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlin.math.abs

private const val DATE_TOLERANCE_DAYS = 3
private const val SIMILAR_AMOUNT_DIVISOR = 10

/**
 * Pairs the rows of [statement] with the operations of one account. Nothing is changed: the result only says which
 * rows have no operation, which operations have no row, and which pairs agree.
 *
 * [operations] are the account's operations dated from three days before the period start through its end.
 */
fun reconcile(
    statement: Statement,
    accountId: AccountId,
    accountCurrency: CurrencyCode,
    operations: List<Operation>,
    ignoredRows: Set<Int>,
    keptOperations: Set<OperationId>,
): Reconciliation {
    val start = statement.period.start
    val end = statement.period.endInclusive
    val windowStart = start.minus(DATE_TOLERANCE_DAYS, DateTimeUnit.DAY)

    val candidates = operations.mapNotNull { operation ->
        val signed = signedMinor(operation, accountId) ?: return@mapNotNull null
        val relevant = operation.date >= windowStart && operation.date <= end &&
            !(operation.reconciled && operation.date < start)
        if (relevant) Candidate(operation, signed) else null
    }

    val matches = greedy(
        pairs = candidates.flatMap { candidate ->
            statement.rows.mapNotNull { row ->
                val distance = distance(row, candidate.operation.date)
                if (row.amount.amountMinor == candidate.signed && distance <= DATE_TOLERANCE_DAYS) {
                    Link(row, candidate, distance, 0L)
                } else {
                    null
                }
            }
        },
    )
    val matchedRows = matches.mapTo(mutableSetOf()) { it.row.index }
    val matchedOperations = matches.mapTo(mutableSetOf()) { it.candidate.operation.id }

    val freeRows = statement.rows.filter { it.index !in matchedRows }
    val freeCandidates = candidates.filter { it.operation.id !in matchedOperations }

    val similar = greedy(
        pairs = freeRows.filter { it.index !in ignoredRows }.flatMap { row ->
            freeCandidates.mapNotNull { candidate ->
                val distance = distance(row, candidate.operation.date)
                val rowAbs = abs(row.amount.amountMinor)
                val delta = abs(abs(candidate.signed) - rowAbs)
                val sameSign = (candidate.signed < 0) == (row.amount.amountMinor < 0)
                if (sameSign && distance <= DATE_TOLERANCE_DAYS && delta != 0L &&
                    delta * SIMILAR_AMOUNT_DIVISOR <= rowAbs
                ) {
                    Link(row, candidate, distance, delta)
                } else {
                    null
                }
            }
        },
    )
    val suggestionByRow = similar.associate { it.row.index to it.candidate.operation }
    val suggestionByOperation = similar.associate { it.candidate.operation.id to it.row }

    val missingInApp = freeRows
        .filter { it.index !in ignoredRows }
        .sortedWith(compareByDescending<StatementRow> { it.postingDate }.thenBy { it.index })
        .map { MissingRow(it, suggestionByRow[it.index]) }

    val missingInStatement = freeCandidates
        .filter { it.operation.date >= start && it.operation.id !in keptOperations }
        .sortedWith(compareByDescending<Candidate> { it.operation.date }.thenBy { it.operation.id.value })
        .map {
            MissingOperation(
                operation = it.operation,
                signedAmount = Money(it.signed, accountCurrency),
                endOfPeriod = it.operation.date >= end.minus(DATE_TOLERANCE_DAYS, DateTimeUnit.DAY),
                suggestedRow = suggestionByOperation[it.operation.id],
            )
        }

    val matched = matches
        .sortedWith(compareByDescending<Link> { it.row.operationDate }.thenBy { it.row.index })
        .map { MatchedPair(it.row, it.candidate.operation) }

    return Reconciliation(
        missingInApp = missingInApp,
        missingInStatement = missingInStatement,
        matched = matched,
        missingInAppTotal = Money(missingInApp.sumOf { it.row.amount.amountMinor }, accountCurrency),
        missingInStatementTotal = Money(missingInStatement.sumOf { it.signedAmount.amountMinor }, accountCurrency),
    )
}

private class Candidate(val operation: Operation, val signed: Long)

private class Link(val row: StatementRow, val candidate: Candidate, val distance: Int, val delta: Long)

private fun greedy(pairs: List<Link>): List<Link> {
    val sorted = pairs.sortedWith(
        compareBy<Link> { it.delta }
            .thenBy { it.distance }
            .thenBy { it.row.index }
            .thenBy { it.candidate.operation.date }
            .thenBy { it.candidate.operation.id.value },
    )
    val usedRows = mutableSetOf<Int>()
    val usedOperations = mutableSetOf<OperationId>()
    val taken = mutableListOf<Link>()
    for (pair in sorted) {
        if (pair.row.index in usedRows || pair.candidate.operation.id in usedOperations) continue
        usedRows.add(pair.row.index)
        usedOperations.add(pair.candidate.operation.id)
        taken.add(pair)
    }
    return taken
}

private fun distance(row: StatementRow, date: LocalDate): Int =
    minOf(abs(date.daysUntil(row.operationDate)), abs(date.daysUntil(row.postingDate)))

private fun signedMinor(operation: Operation, accountId: AccountId): Long? =
    when (val details = operation.details) {
        is OperationDetails.Expense -> if (details.accountId == accountId) -details.amountMinor else null
        is OperationDetails.Income -> if (details.accountId == accountId) details.amountMinor else null
        is OperationDetails.Transfer -> when (accountId) {
            details.fromAccountId -> -details.fromAmountMinor
            details.toAccountId -> details.toAmountMinor
            else -> null
        }
        is OperationDetails.Debt -> when {
            details.accountId != accountId -> null
            details.direction == DebtDirection.GIVEN -> -details.amountMinor
            else -> details.amountMinor
        }
    }
