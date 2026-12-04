package app.moneta.imports.statement.localrun

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.imports.statement.StatementParser
import app.moneta.imports.statement.model.StatementParseResult
import app.moneta.imports.statement.reconcile.reconcile
import app.moneta.imports.statement.xml.SpreadsheetXml
import kotlinx.datetime.daysUntil
import java.io.File
import kotlin.test.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

/**
 * Runs the parser on a real statement and prints only counters, never amounts, names or dates.
 * `STATEMENT_FILE=<path> ./gradlew :import:statement:desktopTest -PstatementLocalRun --rerun-tasks`
 */
class StatementLocalRun {

    @Test
    fun `local run on a real statement`() {
        val path = System.getenv("STATEMENT_FILE")
        if (path.isNullOrBlank()) {
            println("LOCALRUN skipped")
            return
        }
        val text = File(path).readText()
        val sheets = SpreadsheetXml.parse(text).size
        val result = StatementParser.parse(File(path).name, text)
        if (result !is StatementParseResult.Parsed) {
            println("LOCALRUN sheets=$sheets failed=$result")
            return
        }
        val statement = result.statement
        val rows = statement.rows
        val credits = rows.filter { it.amount.amountMinor > 0 }
        val debits = rows.filter { it.amount.amountMinor < 0 }
        val lag = rows.groupingBy { it.operationDate.daysUntil(it.postingDate) }.eachCount().toSortedMap()
        val creditSum = credits.sumOf { it.amount.amountMinor }
        val debitSum = -debits.sumOf { it.amount.amountMinor }

        println(
            "LOCALRUN sheets=$sheets rows=${rows.size} skipped=${statement.skippedRows} credits=${credits.size} " +
                "debits=${debits.size} fx=${rows.count { it.original != null }} fees=${rows.count { it.isBankFee }}",
        )
        println(
            "LOCALRUN periodDays=${statement.period.start.daysUntil(statement.period.endInclusive)} " +
                "postingLagHistogram=${lag.entries.joinToString(",") { "${it.key}:${it.value}" }}",
        )
        println(
            "LOCALRUN summaryConsistent=${statement.opening + statement.inflow - statement.outflow == statement.closing} " +
                "rowsMatchSummary=${creditSum == statement.inflow.amountMinor && debitSum == statement.outflow.amountMinor}",
        )

        val account = AccountId(Uuid.parse("00000000-0000-0000-0000-00000000a001"))
        val timestamp = Instant.fromEpochSeconds(0)
        val meta = RecordMeta(timestamp, timestamp, null, AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000c001")))
        val operations = rows.map { row ->
            val amount = kotlin.math.abs(row.amount.amountMinor)
            Operation(
                id = OperationId(Uuid.fromLongs(0, row.index.toLong() + 1)),
                date = row.operationDate,
                details = if (row.amount.amountMinor < 0) {
                    OperationDetails.Expense(account, amount, null, null)
                } else {
                    OperationDetails.Income(account, amount, null, null)
                },
                comment = null,
                tagIds = emptySet(),
                recurringOperationId = null,
                originalPayee = null,
                externalRef = null,
                meta = meta,
            )
        }
        val reconciliation = reconcile(statement, account, statement.currency, operations, emptySet(), emptySet())
        println(
            "LOCALRUN selfMatch matched=${reconciliation.matched.size} " +
                "unmatched=${reconciliation.missingInApp.size + reconciliation.missingInStatement.size}",
        )
    }
}
