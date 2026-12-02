package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenBudget
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.MappedAllocation
import app.moneytracker.imports.zenmoney.model.StaleAllocation
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val amd = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 2)
private val mapper = DefaultZenmoneyMapper()

private val salaryPeriodDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "AMD"), ZenInstrument(2, "USD")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1, monthStartDay = 26)),
    account = listOf(
        ZenAccount(id = "a-cash", title = "Cash", type = "cash", instrument = 1, inBalance = true),
        ZenAccount(id = "a-usd", title = "Dollars", type = "cash", instrument = 2, inBalance = true),
        ZenAccount(id = "a-deposit", title = "Deposit", type = "cash", instrument = 1, inBalance = false),
    ),
    tag = listOf(
        ZenTag(id = "t-food", title = "Food", showOutcome = true),
        ZenTag(id = "t-salary", title = "Salary", showIncome = true),
    ),
    budget = listOf(
        ZenBudget(tag = "t-food", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("1000"), changed = 700),
    ),
    transaction = listOf(
        ZenTransaction(
            id = "tx-first", date = "2026-10-03", outcome = ZenAmount("10"), income = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
        ),
    ),
)

private val leadInDiff = salaryPeriodDiff.copy(
    transaction = salaryPeriodDiff.transaction + listOf(
        ZenTransaction(
            id = "tx-before-period", date = "2026-11-25", outcome = ZenAmount("40"), income = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-in-period", date = "2026-11-26", outcome = ZenAmount("300"), income = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-month-end", date = "2026-11-30", outcome = ZenAmount("50"), income = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-in-month", date = "2026-12-01", outcome = ZenAmount("70"), income = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-other-currency", date = "2026-11-27", outcome = ZenAmount("5"), income = ZenAmount("0"),
            outcomeAccount = "a-usd", incomeAccount = "a-usd", outcomeInstrument = 2, incomeInstrument = 2,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-refund", date = "2026-11-28", income = ZenAmount("20"), outcome = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-to-deposit", date = "2026-11-29", income = ZenAmount("100"), outcome = ZenAmount("100"),
            outcomeAccount = "a-cash", incomeAccount = "a-deposit", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
    ),
)

private val twoPeriodsDiff = salaryPeriodDiff.copy(
    budget = listOf(
        ZenBudget(tag = "t-food", date = "2026-10-01", income = ZenAmount("0"), outcome = ZenAmount("500"), changed = 600),
        ZenBudget(tag = "t-food", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("1000"), changed = 700),
    ),
)

private val calendarMonthDiff = salaryPeriodDiff.copy(
    user = listOf(ZenUser(id = 10, parent = null, currency = 1, monthStartDay = 1)),
)

private val beforeHistoryDiff = salaryPeriodDiff.copy(
    budget = listOf(
        ZenBudget(tag = "t-food", date = "2026-09-01", income = ZenAmount("0"), outcome = ZenAmount("200"), changed = 500),
    ),
)

private val earlyStartDayDiff = salaryPeriodDiff.copy(
    user = listOf(ZenUser(id = 10, parent = null, currency = 1, monthStartDay = 10)),
)

private val notEnvelopeDiff = salaryPeriodDiff.copy(
    account = salaryPeriodDiff.account + ZenAccount(
        id = "a-card", title = "Card", type = "ccard", instrument = 1, inBalance = true,
    ),
    tag = salaryPeriodDiff.tag + ZenTag(id = "t-both", title = "Both", showIncome = true, showOutcome = true),
    budget = listOf(
        ZenBudget(tag = "t-food", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("1000"), changed = 700),
        ZenBudget(tag = "t-both", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("1000"), changed = 700),
    ),
    transaction = salaryPeriodDiff.transaction + listOf(
        ZenTransaction(
            id = "tx-both-income", date = "2026-11-27", income = ZenAmount("60"), outcome = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-both"),
        ),
        ZenTransaction(
            id = "tx-budget-to-budget", date = "2026-11-27", income = ZenAmount("70"), outcome = ZenAmount("70"),
            outcomeAccount = "a-cash", incomeAccount = "a-card", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-tracking-to-budget", date = "2026-11-27", income = ZenAmount("80"), outcome = ZenAmount("80"),
            outcomeAccount = "a-deposit", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-off-budget", date = "2026-11-27", outcome = ZenAmount("90"), income = ZenAmount("0"),
            outcomeAccount = "a-deposit", incomeAccount = "a-deposit", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
    ),
)

private val foreignTransferDiff = salaryPeriodDiff.copy(
    transaction = salaryPeriodDiff.transaction + ZenTransaction(
        id = "tx-usd-to-deposit", date = "2026-11-27", income = ZenAmount("4000"), outcome = ZenAmount("10"),
        outcomeAccount = "a-usd", incomeAccount = "a-deposit", outcomeInstrument = 2, incomeInstrument = 1,
        tag = listOf("t-food"),
    ),
)

private val changedLeadInDiff = salaryPeriodDiff.copy(
    transaction = salaryPeriodDiff.transaction + listOf(
        ZenTransaction(
            id = "tx-live", date = "2026-11-27", changed = 800, outcome = ZenAmount("30"), income = ZenAmount("0"),
            outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1, incomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-deleted", date = "2026-11-28", changed = 900, deleted = true, outcome = ZenAmount("40"),
            income = ZenAmount("0"), outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1,
            incomeInstrument = 1, tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-before-window", date = "2026-11-20", changed = 1000, outcome = ZenAmount("50"),
            income = ZenAmount("0"), outcomeAccount = "a-cash", incomeAccount = "a-cash", outcomeInstrument = 1,
            incomeInstrument = 1, tag = listOf("t-food"),
        ),
    ),
)

class BudgetPeriodMappingTest {

    @Test
    fun `WHEN month starts on 26th EXPECT plan of row moved to next month with key of that month`() {
        // Prepare
        val expected = listOf(
            MappedAllocation(
                categoryZenId = "t-food",
                month = YearMonth(2026, 12),
                amount = Money(100_000, amd),
                externalId = "t-food|2026-12-01",
                zenChanged = Instant.fromEpochSeconds(700),
            ),
        )

        // Do
        val actual = mapper.map(salaryPeriodDiff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month starts on 1st EXPECT plan stays in its month with old key`() {
        // Prepare
        val expected = listOf(
            MappedAllocation(
                categoryZenId = "t-food",
                month = YearMonth(2026, 11),
                amount = Money(100_000, amd),
                externalId = "t-food|2026-11-01",
                zenChanged = Instant.fromEpochSeconds(700),
            ),
        )

        // Do
        val actual = mapper.map(calendarMonthDiff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations around period start EXPECT lead in spend counts only period days before month in main currency`() {
        // Prepare
        val expected = listOf(43_000L)

        // Do
        val actual = mapper.map(leadInDiff, emptySet(), today).allocations.map { it.leadInSpendMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month starts on 15th or earlier EXPECT plan stays in its month`() {
        // Prepare
        val expected = listOf(YearMonth(2026, 11))

        // Do
        val actual = mapper.map(earlyStartDayDiff, emptySet(), today).allocations.map { it.month }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations do not touch envelopes EXPECT nothing counted in lead in spend`() {
        // Prepare
        val expected = listOf(0L, 0L)

        // Do
        val actual = mapper.map(notEnvelopeDiff, emptySet(), today).allocations.map { it.leadInSpendMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from foreign currency budget account to main currency tracking EXPECT counted by received amount`() {
        // Prepare
        val expected = listOf(400_000L)

        // Do
        val actual = mapper.map(foreignTransferDiff, emptySet(), today).allocations.map { it.leadInSpendMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations of lead in changed EXPECT latest change of window kept with deleted ones`() {
        // Prepare
        val expected = listOf(Instant.fromEpochSeconds(900))

        // Do
        val actual = mapper.map(changedLeadInDiff, emptySet(), today).allocations.map { it.leadInChanged }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row of next month exists EXPECT its amount kept as unshifted amount of the key`() {
        // Prepare
        val expected = listOf(Money(100_000, amd), null)

        // Do
        val actual = mapper.map(twoPeriodsDiff, emptySet(), today).allocations.map { it.unshiftedAmount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN key of row date has no row now EXPECT it listed as stale with old amount`() {
        // Prepare
        val expected = listOf(StaleAllocation("t-food|2026-11-01", Money(100_000, amd)))

        // Do
        val actual = mapper.map(salaryPeriodDiff, emptySet(), today).staleAllocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month starts on 1st EXPECT no stale allocations`() {
        // Prepare
        val expected = emptyList<StaleAllocation>()

        // Do
        val actual = mapper.map(calendarMonthDiff, emptySet(), today).staleAllocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period of row ends in first month of history EXPECT allocation in that month`() {
        // Prepare
        val expected = listOf(YearMonth(2026, 10))

        // Do
        val actual = mapper.map(beforeHistoryDiff, emptySet(), today).allocations.map { it.month }

        // Check
        assertEquals(expected, actual)
    }
}
