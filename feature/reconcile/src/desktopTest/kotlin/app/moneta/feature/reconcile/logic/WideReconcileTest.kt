package app.moneta.feature.reconcile.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.imports.statement.StatementParser
import app.moneta.imports.statement.model.StatementParseResult
import app.moneta.imports.statement.reconcile.reconcile
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000000a")))
private val card = Account(cardId, "Карта", AccountType.CARD, AMD, true, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)

private fun operation(number: Int, amountMinor: Long, day: Int, reconciled: Boolean = false) = Operation(
    id = OperationId(Uuid.parse("00000000-0000-0000-0000-0000000000$number")),
    date = LocalDate(2026, 11, day),
    details = OperationDetails.Expense(cardId, amountMinor, null, null),
    comment = null,
    tagIds = emptySet(),
    meta = meta,
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    reconciled = reconciled,
)

/** Against rows 0 (1 200 on the 5th) exactly, 1 (3 100 on the 10th) similarly; 2 and 3 have nothing. */
private val matching = operation(11, 120_000, 5)
private val similar = operation(12, 300_000, 10)
private val alone = operation(13, 77_700, 20)

class WideReconcileTest {
    private fun result(operations: List<Operation>, showMatched: Boolean = true): WideResultUi {
        val statement = (StatementParser.parse("statement.xls", SYNTHETIC_STATEMENT_FILE) as StatementParseResult.Parsed).statement
        val reconciliation = reconcile(statement, cardId, AMD, operations, emptySet(), emptySet())
        val lookups = ReconcileLookups(listOf(card), emptyList(), emptyList(), LocalDate(2026, 12, 1))
        return WideReconcile.result(statement, card, reconciliation, Money(0, AMD), lookups, showMatched)
    }

    @Test
    fun `WHEN there is a similar pair EXPECT one row for it and every operation once`() {
        // Prepare
        val operations = listOf(matching, similar, alone)
        val expected = listOf(
            Triple(WideKind.OnlyStatement, 3, null),
            Triple(WideKind.OnlyApp, null, alone.id),
            Triple(WideKind.OnlyStatement, 2, null),
            Triple(WideKind.Similar, 1, similar.id),
            Triple(WideKind.Matched, 0, matching.id),
        )

        // Do
        val actual = result(operations).rows.map { Triple(it.kind, it.statement?.rowIndex, it.operation?.id) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the matched rows are hidden EXPECT the counters of all and of what is left`() {
        // Prepare
        val expected = Triple(4, 5, 4)

        // Do
        val actual = result(listOf(matching, similar, alone), showMatched = false)
            .let { Triple(it.todo, it.all, it.visible.size) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a matched operation is marked already EXPECT it not pending`() {
        // Prepare
        val marked = operation(14, 990_000, 15, reconciled = true)
        val expected = listOf(matching)

        // Do
        val actual = result(listOf(matching, marked)).pending

        // Check
        assertEquals(expected, actual)
    }
}
