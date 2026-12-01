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
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportWarning
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.MappedAllocation
import app.moneytracker.imports.zenmoney.model.MappedSkip
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val RUB = CurrencyCode("RUB")
private val today = LocalDate(2026, 1, 15)
private val mapper = DefaultZenmoneyMapper()

private val baseDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "RUB")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1)),
    account = listOf(ZenAccount(id = "acc", title = "Wallet", type = "cash", instrument = 1, inBalance = true)),
    tag = listOf(ZenTag(id = "tag-food", title = "Food", showOutcome = true)),
    transaction = listOf(
        ZenTransaction(
            id = "tx-first",
            date = "2024-01-10",
            outcome = ZenAmount("10"),
            outcomeAccount = "acc",
            incomeAccount = "acc",
            outcomeInstrument = 1,
            incomeInstrument = 1,
        ),
    ),
)

private val enteredBudget = ZenBudget(
    tag = "tag-food",
    date = "2024-02-01",
    income = ZenAmount("0"),
    outcome = ZenAmount("15000"),
    changed = 500,
)

private val expectedAllocation = MappedAllocation(
    categoryZenId = "tag-food",
    month = YearMonth(2024, 2),
    amount = Money(1_500_000, RUB),
    externalId = "tag-food|2024-02-01",
    zenChanged = Instant.fromEpochSeconds(500),
)

class BudgetMappingTest {

    @Test
    fun `WHEN budget row has outcome EXPECT allocation with composite external id`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget))
        val expected = listOf(expectedAllocation)

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget outcome is zero EXPECT zero allocation with zero skip reason`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(outcome = ZenAmount("0"))))
        val expected = listOf(expectedAllocation.copy(amount = Money(0, RUB), zeroSkipReason = SkipReason.BUDGET_ZERO))

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget outcome is zero EXPECT nothing skipped by mapper`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(outcome = ZenAmount("0"))))
        val expected = emptyList<MappedSkip>()

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget row has only income EXPECT zero allocation with income not moved reason`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(income = ZenAmount("500"), outcome = ZenAmount("0"))))
        val expected = listOf(
            expectedAllocation.copy(amount = Money(0, RUB), zeroSkipReason = SkipReason.BUDGET_INCOME_NOT_MOVED),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero budget row precedes the first operation month EXPECT skipped as zero`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(date = "2023-12-01", outcome = ZenAmount("0"))))
        val expected = listOf(MappedSkip(EntityKind.ALLOCATION, SkipReason.BUDGET_ZERO))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget row has income and outcome EXPECT only outcome moved`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(income = ZenAmount("500"))))
        val expected = listOf(expectedAllocation)

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget row has the zero uuid tag EXPECT skipped as total row`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(tag = "00000000-0000-0000-0000-000000000000")))
        val expected = listOf(MappedSkip(EntityKind.ALLOCATION, SkipReason.BUDGET_TOTAL_ROW))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget row has no tag EXPECT skipped as no category`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(tag = null)))
        val expected = listOf(MappedSkip(EntityKind.ALLOCATION, SkipReason.BUDGET_NO_CATEGORY))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget month precedes the first operation month EXPECT skipped as before history`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(date = "2023-12-01")))
        val expected = listOf(MappedSkip(EntityKind.ALLOCATION, SkipReason.BUDGET_BEFORE_HISTORY))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget month equals the first operation month EXPECT allocation kept`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(date = "2024-01-01")))
        val expected = listOf(
            expectedAllocation.copy(month = YearMonth(2024, 1), externalId = "tag-food|2024-01-01"),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget outcome is negative EXPECT carried over as is`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(outcome = ZenAmount("-500"))))
        val expected = listOf(expectedAllocation.copy(amount = Money(-50_000, RUB)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget outcome is fractional EXPECT minor units`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(outcome = ZenAmount("1234.5"))))
        val expected = listOf(expectedAllocation.copy(amount = Money(123_450, RUB)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).allocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget rows exist EXPECT planned amounts warning`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget))
        val expected = listOf(ImportWarning(ImportWarningKind.BUDGET_INCLUDES_PLANNED))

        // Do
        val actual = mapper.map(diff, emptySet(), today).warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero budget row has unknown tag EXPECT skipped as zero`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(tag = "tag-unknown", outcome = ZenAmount("0"))))
        val expected = listOf(MappedSkip(EntityKind.ALLOCATION, SkipReason.BUDGET_ZERO))

        // Do
        val actual = mapper.map(diff, emptySet(), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget outcome rounds to zero EXPECT no rounding warning`() {
        // Prepare
        val diff = baseDiff.copy(budget = listOf(enteredBudget.copy(outcome = ZenAmount("0.001"))))
        val expected = listOf(ImportWarning(ImportWarningKind.BUDGET_INCLUDES_PLANNED))

        // Do
        val actual = mapper.map(diff, emptySet(), today).warnings

        // Check
        assertEquals(expected, actual)
    }
}
