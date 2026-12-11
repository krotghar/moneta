package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.GoalMoveId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val meta = RecordMeta(Instant.fromEpochMilliseconds(1_000), Instant.fromEpochMilliseconds(1_000), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000aa")))
private val savings = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val tripId = SavingsGoalId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val repairId = SavingsGoalId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val today = LocalDate(2026, 12, 1)
private val trip = SavingsGoal(tripId, savings, "Отпуск", 150_000_000, null, 0, null, meta)
private val repair = SavingsGoal(repairId, savings, "Ремонт", 300_000_000, null, 1, null, meta)
private val savingsWithTrip: Map<AccountId, AccountGoals> =
    mapOf(savings to GoalLedger.of(savings, 0, listOf(trip), emptyList(), emptyMap(), today, 1))
private val AMD = CurrencyCode("AMD")
private val tripIn = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000101")), tripId, today, 4_000_000, null, meta)
private val savingsWithTwo: AccountGoals = GoalLedger.of(savings, 0, listOf(trip, repair), emptyList(), emptyMap(), today, 1)

class GoalChoiceTest {

    @Test
    fun `WHEN transfer leaves an account with goals for one without EXPECT taken from the goals of the source`() {
        // Prepare
        val expected = GoalSide(savings, GoalDirection.Out)

        // Do
        val actual = GoalChoice.side(EntryKind.Transfer, savings, card, savingsWithTrip)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense from an account without goals EXPECT no goal side`() {
        // Do
        val actual = GoalChoice.side(EntryKind.Expense, card, null, savingsWithTrip)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN account has two goals and nothing picked EXPECT unassigned`() {
        // Do
        val actual = GoalChoice.resolve(GoalSide(savings, GoalDirection.In), pick = null, linked = null, goals = savingsWithTwo)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN pick was made on another account EXPECT the earlier link kept`() {
        // Prepare
        val expected = repairId

        // Do
        val actual = GoalChoice.resolve(GoalSide(savings, GoalDirection.In), GoalPick(card, null), linked = repairId, goals = savingsWithTwo)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN withdrawal is bigger than the goal holds EXPECT note with the part from unassigned money`() {
        // Prepare
        val holding = GoalLedger.of(savings, 10_000_000, listOf(trip), listOf(tripIn), emptyMap(), today, 1)
        val expected = "из цели ${formatAmount(Money(4_000_000, AMD), AmountSign.Auto)}, ещё ${formatAmount(Money(1_000_000, AMD), AmountSign.Auto)} из не разложенного"

        // Do
        val actual = GoalChoice.row(GoalSide(savings, GoalDirection.Out), tripId, holding, AMD, effectMinor = -5_000_000).note

        // Check
        assertEquals(expected, actual)
    }
}
