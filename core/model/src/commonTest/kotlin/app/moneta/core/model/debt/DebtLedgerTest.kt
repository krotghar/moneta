package app.moneta.core.model.debt

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)

private val amdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val usdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val currencies = mapOf(amdCard to AMD, usdCard to USD)

private val aram = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val karen = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000042"))
private val payees = listOf(
    Payee(aram, "Aram", null, meta),
    Payee(karen, "Karen", null, meta),
)

private val today = LocalDate(2026, 12, 2)

private val give50 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000061")), LocalDate(2026, 10, 12),
    OperationDetails.Debt(amdCard, 50_000, DebtDirection.GIVEN, aram), null, emptySet(), null, null, null, meta,
)
private val take20 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000062")), LocalDate(2026, 10, 20),
    OperationDetails.Debt(amdCard, 20_000, DebtDirection.RECEIVED, aram), "back", emptySet(), null, null, null, meta,
)
private val return30 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000063")), LocalDate(2026, 11, 1),
    OperationDetails.Debt(amdCard, 30_000, DebtDirection.RECEIVED, aram), null, emptySet(), null, null, null, meta,
)
private val give80 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000064")), LocalDate(2026, 11, 10),
    OperationDetails.Debt(amdCard, 80_000, DebtDirection.GIVEN, aram), null, emptySet(), null, null, null, meta,
)
private val return30Again = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000065")), LocalDate(2026, 11, 25),
    OperationDetails.Debt(amdCard, 30_000, DebtDirection.RECEIVED, aram), null, emptySet(), null, null, null, meta,
)
private val futureGive = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000066")), LocalDate(2026, 12, 20),
    OperationDetails.Debt(amdCard, 10_000, DebtDirection.GIVEN, aram), null, emptySet(), null, null, null, meta,
)
private val giveDollars = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000067")), LocalDate(2026, 11, 5),
    OperationDetails.Debt(usdCard, 100, DebtDirection.GIVEN, aram), null, emptySet(), null, null, null, meta,
)
private val borrowFromKaren = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000068")), LocalDate(2026, 11, 3),
    OperationDetails.Debt(amdCard, 40_000, DebtDirection.RECEIVED, karen), null, emptySet(), null, null, null, meta,
)

private val give50AtStart = give50
private val take70 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000069")), LocalDate(2026, 10, 25),
    OperationDetails.Debt(amdCard, 70_000, DebtDirection.RECEIVED, aram), null, emptySet(), null, null, null, meta,
)

class DebtLedgerTest {

    @Test
    fun `WHEN only received debt EXPECT negative saldo of what the user owes`() {
        // Prepare
        val expected = listOf(DebtBalance(AMD, -40_000, LocalDate(2026, 11, 3), 40_000, 0))

        // Do
        val actual = DebtLedger.people(listOf(borrowFromKaren), currencies, payees, today).single().balances

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is partly offset by received EXPECT difference as saldo`() {
        // Prepare
        val expected = listOf(DebtBalance(AMD, 30_000, LocalDate(2026, 10, 12), 50_000, 20_000))

        // Do
        val actual = DebtLedger.people(listOf(give50, take20), currencies, payees, today).single().balances

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saldo returned to zero and new debt given EXPECT cycle starts at the new debt`() {
        // Prepare
        val operations = listOf(give50, take20, return30, give80, return30Again)
        val expected = listOf(DebtBalance(AMD, 50_000, LocalDate(2026, 11, 10), 80_000, 30_000))

        // Do
        val actual = DebtLedger.people(operations, currencies, payees, today).single().balances

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saldo is zero EXPECT person settled with empty cycle`() {
        // Prepare
        val expected = DebtPerson(aram, "Aram", listOf(DebtBalance(AMD, 0, null, 0, 0)), LocalDate(2026, 11, 1))

        // Do
        val actual = DebtLedger.people(listOf(give50, take20, return30), currencies, payees, today).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person has debts in two currencies EXPECT balance per currency`() {
        // Prepare
        val expected = listOf(
            DebtBalance(AMD, 80_000, LocalDate(2026, 11, 10), 80_000, 0),
            DebtBalance(USD, 100, LocalDate(2026, 11, 5), 100, 0),
        )

        // Do
        val actual = DebtLedger.people(listOf(give80, giveDollars), currencies, payees, today).single().balances

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT it outside the saldo`() {
        // Prepare
        val expected = listOf(DebtBalance(AMD, 80_000, LocalDate(2026, 11, 10), 80_000, 0))

        // Do
        val actual = DebtLedger.people(listOf(give80, futureGive), currencies, payees, today).single().balances

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history requested EXPECT newest first with saldo after each row`() {
        // Prepare
        val expected = listOf(
            DebtHistoryRow(return30.id, return30.date, amdCard, DebtDirection.RECEIVED, 30_000, AMD, 0, null),
            DebtHistoryRow(take20.id, take20.date, amdCard, DebtDirection.RECEIVED, 20_000, AMD, 30_000, "back"),
            DebtHistoryRow(give50.id, give50.date, amdCard, DebtDirection.GIVEN, 50_000, AMD, 50_000, null),
        )

        // Do
        val actual = DebtLedger.history(listOf(give50, take20, return30, borrowFromKaren), currencies, aram)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history has future operation EXPECT it listed with continued saldo`() {
        // Prepare
        val expected = DebtHistoryRow(futureGive.id, futureGive.date, amdCard, DebtDirection.GIVEN, 10_000, AMD, 90_000, null)

        // Do
        val actual = DebtLedger.history(listOf(give80, futureGive), currencies, aram).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saldo changes sign without passing zero EXPECT a new cycle from that operation`() {
        // Prepare
        val expected = listOf(DebtBalance(AMD, -20_000, LocalDate(2026, 10, 25), 20_000, 0))

        // Do
        val actual = DebtLedger.people(listOf(give50AtStart, take70), currencies, payees, today).single().balances

        // Check
        assertEquals(expected, actual)
    }
}
