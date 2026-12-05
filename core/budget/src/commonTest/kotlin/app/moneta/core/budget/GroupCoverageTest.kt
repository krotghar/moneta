package app.moneta.core.budget

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val december = YearMonth(2026, 12)
private val pool = CategoryId(Uuid.fromLongs(0, 1))
private val first = CategoryId(Uuid.fromLongs(0, 2))
private val second = CategoryId(Uuid.fromLongs(0, 3))
private val account = AccountId(Uuid.fromLongs(0, 4))

private val spending3000On5th = BreakdownLine.OperationLine(
    OperationId(Uuid.fromLongs(0, 11)), LocalDate(2026, 12, 5), OperationKind.EXPENSE, account, first,
    Money(3_000, AMD), null, Money(-3_000, AMD),
)
private val refund1000On9th = BreakdownLine.OperationLine(
    OperationId(Uuid.fromLongs(0, 12)), LocalDate(2026, 12, 9), OperationKind.INCOME, account, first,
    Money(1_000, AMD), null, Money(1_000, AMD),
)
private val spending2000On15th = BreakdownLine.OperationLine(
    OperationId(Uuid.fromLongs(0, 13)), LocalDate(2026, 12, 15), OperationKind.EXPENSE, account, first,
    Money(2_000, AMD), null, Money(-2_000, AMD),
)
private val spending500On2nd = BreakdownLine.OperationLine(
    OperationId(Uuid.fromLongs(0, 14)), LocalDate(2026, 12, 2), OperationKind.EXPENSE, account, first,
    Money(500, AMD), null, Money(-500, AMD),
)

private val firstMemberMinus1000 = CoverageMember(first, "First", -1_000, LocalDate(2026, 12, 5))
private val secondMemberMinus2000 = CoverageMember(second, "Second", -2_000, LocalDate(2026, 12, 6))
private val secondMemberPlus300 = CoverageMember(second, "Second", 300, null)

class GroupCoverageTest {
    @Test
    fun `WHEN allocation is negative EXPECT it went negative on the first day of the month`() {
        // Prepare
        val expected = LocalDate(2026, 12, 1)

        // Do
        val actual = GroupCoverage.wentNegative(december, -100, emptyList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance never gets below zero EXPECT no date`() {
        // Prepare
        val expected: LocalDate? = null

        // Do
        val actual = GroupCoverage.wentNegative(december, 3_000, listOf(spending3000On5th))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending in the list goes before an earlier one EXPECT operations are taken by date`() {
        // Prepare
        val expected = LocalDate(2026, 12, 5)

        // Do
        val actual = GroupCoverage.wentNegative(december, 3_000, listOf(spending2000On15th, spending500On2nd, spending3000On5th))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refund brings balance back and spending takes it down again EXPECT the second date`() {
        // Prepare
        val expected = LocalDate(2026, 12, 15)

        // Do
        val actual = GroupCoverage.wentNegative(december, 2_500, listOf(spending3000On5th, refund1000On9th, spending2000On15th))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refund brings balance back to zero or more EXPECT no date`() {
        // Prepare
        val expected: LocalDate? = null

        // Do
        val actual = GroupCoverage.wentNegative(december, 2_500, listOf(spending3000On5th, refund1000On9th))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope is covering EXPECT all coverage lines sum to zero`() {
        // Prepare
        val expected = Money(0, AMD)

        // Do
        val lines = GroupCoverage.cover(december, pool, 2_500, listOf(firstMemberMinus1000, secondMemberMinus2000), AMD)
        val actual = lines.values.flatten().fold(Money(0, AMD)) { sum, line -> sum + line.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope is short EXPECT children are covered in the queue order and the last one by the rest`() {
        // Prepare
        val expected = mapOf(
            first to listOf(BreakdownLine.CoveredFromGroupLine(first, pool, december, Money(1_000, AMD))),
            pool to listOf(
                BreakdownLine.CoveredChildLine(pool, first, december, Money(-1_000, AMD)),
                BreakdownLine.CoveredChildLine(pool, second, december, Money(-1_500, AMD)),
            ),
            second to listOf(BreakdownLine.CoveredFromGroupLine(second, pool, december, Money(1_500, AMD))),
        )

        // Do
        val actual = GroupCoverage.cover(december, pool, 2_500, listOf(secondMemberMinus2000, firstMemberMinus1000), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope is zero or negative EXPECT no coverage`() {
        // Prepare
        val expected = listOf(
            emptyMap<CategoryId, List<BreakdownLine>>(),
            emptyMap<CategoryId, List<BreakdownLine>>(),
        )

        // Do
        val actual = listOf(0L, -500L).map {
            GroupCoverage.cover(december, pool, it, listOf(firstMemberMinus1000), AMD)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN child has plus EXPECT it is not touched`() {
        // Prepare
        val expected = emptyMap<CategoryId, List<BreakdownLine>>()

        // Do
        val actual = GroupCoverage.cover(december, pool, 5_000, listOf(secondMemberPlus300), AMD)

        // Check
        assertEquals(expected, actual)
    }
}
