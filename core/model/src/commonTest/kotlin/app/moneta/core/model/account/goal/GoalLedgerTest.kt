package app.moneta.core.model.account.goal

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.plan.GoalProgress
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val meta = RecordMeta(Instant.fromEpochMilliseconds(1_000), Instant.fromEpochMilliseconds(1_000), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000aa")))
private val savings = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val tripId = SavingsGoalId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val repairId = SavingsGoalId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val today = LocalDate(2026, 12, 1)
private const val STEP = 100_000L

private val trip = SavingsGoal(tripId, savings, "Отпуск", 150_000_000, LocalDate(2027, 6, 1), 0, null, meta)
private val repair = SavingsGoal(repairId, savings, "Ремонт", 300_000_000, null, 1, null, meta)

private val depositId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val withdrawalId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val deposit = Operation(depositId, today, OperationDetails.Transfer(card, 5_000_000, savings, 5_000_000, null), null, emptySet(), null, null, null, meta)
private val bigWithdrawal = Operation(withdrawalId, today, OperationDetails.Transfer(savings, 12_000_000, card, 12_000_000, null), null, emptySet(), null, null, null, meta)

private val handIn = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000101")), tripId, LocalDate(2026, 11, 1), 10_000_000, null, meta)
private val linkedDeposit = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000102")), tripId, today, null, depositId, meta)
private val linkedWithdrawal = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000103")), tripId, LocalDate(2026, 12, 2), null, withdrawalId, meta)

class GoalLedgerTest {

    @Test
    fun `WHEN hand move and linked deposit EXPECT goals and unassigned rest of balance`() {
        // Prepare
        val expected = AccountGoals(
            savings,
            listOf(
                GoalState(trip, 15_000_000, GoalProgress(10, 135_000_000, false), 22_500_000),
                GoalState(repair, 0, GoalProgress(0, 300_000_000, false), null),
            ),
            unassignedMinor = 185_000_000,
        )

        // Do
        val actual = GoalLedger.of(savings, 200_000_000, listOf(repair, trip), listOf(handIn, linkedDeposit), mapOf(depositId to deposit), today, STEP)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN withdrawal bigger than the goal EXPECT goal at zero and the rest taken from unassigned`() {
        // Prepare
        val expected = 0L to 92_000_000L

        // Do
        val ledger = GoalLedger.of(
            savings, 92_000_000, listOf(trip), listOf(handIn, linkedWithdrawal), mapOf(withdrawalId to bigWithdrawal), today, STEP,
        )
        val actual = ledger.goals.single().savedMinor to ledger.unassignedMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN linked operation deleted EXPECT it counts nothing`() {
        // Prepare
        val expected = 10_000_000L

        // Do
        val actual = GoalLedger.savedOf(listOf(handIn, linkedDeposit), savings, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN linked operation moved to another account EXPECT it counts nothing`() {
        // Prepare
        val elsewhere = Operation(depositId, today, OperationDetails.Expense(card, 5_000_000, null, null), null, emptySet(), null, null, null, meta)
        val expected = 10_000_000L

        // Do
        val actual = GoalLedger.savedOf(listOf(handIn, linkedDeposit), savings, mapOf(depositId to elsewhere))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal of another account EXPECT it left out`() {
        // Prepare
        val other = trip.copy(accountId = card)
        val expected = emptyList<GoalState>()

        // Do
        val actual = GoalLedger.of(savings, 0, listOf(other), emptyList(), emptyMap(), today, STEP).goals

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations of every kind EXPECT their effect on the account`() {
        // Prepare
        val expected = listOf(-300L, 200L, 5_000_000L, -12_000_000L, 0L)

        // Do
        val actual = listOf(
            OperationDetails.Expense(savings, 300, null, null),
            OperationDetails.Income(savings, 200, null, null),
            deposit.details,
            bigWithdrawal.details,
            OperationDetails.Expense(card, 300, null, null),
        ).map { GoalLedger.effectOn(it, savings) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal closed EXPECT no monthly need`() {
        // Prepare
        val closed = trip.copy(closedAt = Instant.fromEpochMilliseconds(2_000))
        val expected: Long? = null

        // Do
        val actual = GoalLedger.of(savings, 0, listOf(closed), emptyList(), emptyMap(), today, STEP).goals.single().monthlyNeedMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN move has both amount and operation EXPECT rejected`() {
        // Prepare
        val expected = true

        // Do
        val actual = runCatching { GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000109")), tripId, today, 100, depositId, meta) }.isFailure

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN withdrawal with an earlier date written after the goal was filled EXPECT it takes from the goal`() {
        // Prepare
        val laterMeta = meta.copy(createdAt = Instant.fromEpochMilliseconds(5_000))
        val filledToday = handIn.copy(date = today)
        val backdated = linkedWithdrawal.copy(date = LocalDate(2026, 11, 5), meta = laterMeta)
        val expected = 0L

        // Do
        val actual = GoalLedger.savedOf(listOf(filledToday, backdated), savings, mapOf(withdrawalId to bigWithdrawal))

        // Check
        assertEquals(expected, actual)
    }
}
