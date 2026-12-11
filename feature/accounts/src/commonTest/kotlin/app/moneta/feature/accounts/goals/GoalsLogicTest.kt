package app.moneta.feature.accounts.goals

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.GoalMoveId
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.accounts.logic.GoalStripUi
import app.moneta.feature.accounts.logic.plainAmount
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(Instant.fromEpochMilliseconds(1_000), Instant.fromEpochMilliseconds(1_000), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000aa")))
private val savings = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val tripId = SavingsGoalId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val repairId = SavingsGoalId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val today = LocalDate(2026, 12, 11)
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val withdrawalId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000201"))
private val withdrawal = Operation(withdrawalId, LocalDate(2026, 12, 2), OperationDetails.Transfer(savings, 120_000_000, card, 120_000_000, null), null, emptySet(), null, null, null, meta)
private val tripOut = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000103")), tripId, LocalDate(2026, 12, 2), null, withdrawalId, meta)
private val trip = SavingsGoal(tripId, savings, "Отпуск", 150_000_000, LocalDate(2027, 6, 1), 0, null, meta)
private val repair = SavingsGoal(repairId, savings, "Ремонт", 300_000_000, null, 1, null, meta)
private val tripIn = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000101")), tripId, LocalDate(2026, 11, 1), 90_000_000, null, meta)
private val repairIn = GoalMove(GoalMoveId(Uuid.parse("00000000-0000-0000-0000-000000000102")), repairId, LocalDate(2026, 11, 1), 102_000_000, null, meta)

/** Balance 2 000 000 ֏: 900 000 in «Отпуск», 1 020 000 in «Ремонт», 80 000 unassigned. */
private val twoGoals: AccountGoals =
    GoalLedger.of(savings, 200_000_000, listOf(trip, repair), listOf(tripIn, repairIn), emptyMap(), today, 100_000)

class GoalsLogicTest {

    @Test
    fun `WHEN goals block built EXPECT saved of target, month and need, no date and unassigned`() {
        // Prepare
        val expected = listOf(
            "${plainAmount(90_000_000, AMD)} из ${plainAmount(150_000_000, AMD)} · к июню · ≈ ${plainAmount(12_000_000, AMD)} в месяц",
            "${plainAmount(102_000_000, AMD)} из ${plainAmount(300_000_000, AMD)} · без срока",
            "Не разложено · ${formatAmount(Money(8_000_000, AMD), AmountSign.Auto)}",
        )

        // Do
        val block = GoalTexts.block(twoGoals, AMD, today)
        val actual = block.open.map { it.line } + block.unassigned

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal holds its target EXPECT reached text`() {
        // Prepare
        val full = GoalLedger.of(savings, 150_000_000, listOf(trip), listOf(tripIn.copy(amountMinor = 150_000_000)), emptyMap(), today, 100_000)
        val expected = "${plainAmount(150_000_000, AMD)} из ${plainAmount(150_000_000, AMD)} · цель достигнута"

        // Do
        val actual = GoalTexts.row(full.goals.single(), AMD, today).line

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more typed than lies unassigned EXPECT error`() {
        // Prepare
        val typed = mapOf<SavingsGoalId?, Long>(tripId to 5_000_000, repairId to 5_000_000)
        val expected = "Не разложено только ${formatAmount(Money(8_000_000, AMD), AmountSign.Auto)}"

        // Do
        val actual = GoalSplit.error(twoGoals, null, typed, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more moved than the source goal holds EXPECT error with its name`() {
        // Prepare
        val typed = mapOf<SavingsGoalId?, Long>(repairId to 100_000_000)
        val expected = "В «Отпуск» только ${formatAmount(Money(90_000_000, AMD), AmountSign.Auto)}"

        // Do
        val actual = GoalSplit.error(twoGoals, tripId, typed, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a minus typed EXPECT error`() {
        // Prepare
        val typed = mapOf<SavingsGoalId?, Long>(tripId to -1_000_000)
        val expected = "Сумма — больше нуля"

        // Do
        val actual = GoalSplit.error(twoGoals, null, typed, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unassigned money laid out in two goals EXPECT no error, nothing left and both moves`() {
        // Prepare
        val typed = mapOf<SavingsGoalId?, Long>(tripId to 5_000_000, repairId to 3_000_000)
        val expected = Triple(null, 0L, mapOf(tripId to 5_000_000L, repairId to 3_000_000L))

        // Do
        val actual = Triple(GoalSplit.error(twoGoals, null, typed, AMD), GoalSplit.leftMinor(twoGoals, null, typed), GoalSplit.moves(null, typed))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN moved from a goal to another one and to the unassigned EXPECT the source gives the whole sum`() {
        // Prepare
        val typed = mapOf<SavingsGoalId?, Long>(tripId to 2_000_000, null to 1_000_000)
        val expected = mapOf(tripId to 2_000_000L, repairId to -3_000_000L)

        // Do
        val actual = GoalSplit.moves(repairId, typed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero typed EXPECT no moves`() {
        // Prepare
        val typed = mapOf<SavingsGoalId?, Long>(tripId to 0)
        val expected = emptyMap<SavingsGoalId, Long>()

        // Do
        val actual = GoalSplit.moves(repairId, typed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has two open goals EXPECT bar with count and total percent`() {
        // Prepare
        val expected = GoalStripUi(0.43f, "2 цели · 43\u00A0%")

        // Do
        val actual = GoalTexts.strip(twoGoals.goals, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has one open goal EXPECT bar with its name and target`() {
        // Prepare
        val expected = GoalStripUi(0.6f, "Отпуск · 60\u00A0% из ${plainAmount(150_000_000, AMD)}")

        // Do
        val actual = GoalTexts.strip(twoGoals.goals.take(1), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal form has no name or no amount EXPECT the first problem`() {
        // Prepare
        val expected = listOf<GoalForm.Result>(
            GoalForm.Result.Invalid("Назовите цель"),
            GoalForm.Result.Invalid("Сумма цели — больше нуля"),
            GoalForm.Result.Valid(SavingsGoalInput("Отпуск", 150_000_000, null)),
        )

        // Do
        val actual = listOf(
            GoalForm(" ", "1 500 000").validate(AMD),
            GoalForm("Отпуск", "0").validate(AMD),
            GoalForm(" Отпуск ", "1\u2006\u2060500\u2006000").validate(AMD),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal paid more than it held EXPECT history shows only what left the goal`() {
        // Prepare
        val ledger = GoalLedger.of(savings, 80_000_000, listOf(trip), listOf(tripIn, tripOut), mapOf(withdrawalId to withdrawal), today, 100_000)
        val expected = listOf(
            GoalHistoryRowUi("2 декабря", "Перевод", formatAmount(Money(-90_000_000, AMD), AmountSign.Explicit)),
            GoalHistoryRowUi("1 ноября", "Положено", formatAmount(Money(90_000_000, AMD), AmountSign.Explicit)),
        )

        // Do
        val actual = GoalTexts.history(listOf(tripIn, tripOut), mapOf(withdrawalId to withdrawal), ledger.goals.single(), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more laid out than the account holds EXPECT the over line`() {
        // Prepare
        val over = GoalLedger.of(savings, 180_000_000, listOf(trip, repair), listOf(tripIn, repairIn), emptyMap(), today, 100_000)
        val expected = "Разложено больше, чем на счёте, на ${formatAmount(Money(12_000_000, AMD), AmountSign.None)}"

        // Do
        val actual = GoalTexts.block(over, AMD, today).unassigned

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money taken back from a goal EXPECT a minus move and the rest still over`() {
        // Prepare
        val over = GoalLedger.of(savings, 180_000_000, listOf(trip, repair), listOf(tripIn, repairIn), emptyMap(), today, 100_000)
        val typed = mapOf(tripId to 5_000_000L)
        val expected = Triple(mapOf(tripId to -5_000_000L), 7_000_000L, null)

        // Do
        val actual = Triple(GoalSplit.takeBackMoves(typed), GoalSplit.overMinor(over, typed), GoalSplit.takeBackError(over, typed, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more taken back than a goal holds EXPECT error with its name`() {
        // Prepare
        val typed = mapOf(tripId to 100_000_000L)
        val expected = "В «Отпуск» только ${formatAmount(Money(90_000_000, AMD), AmountSign.Auto)}"

        // Do
        val actual = GoalSplit.takeBackError(twoGoals, typed, AMD)

        // Check
        assertEquals(expected, actual)
    }
}
