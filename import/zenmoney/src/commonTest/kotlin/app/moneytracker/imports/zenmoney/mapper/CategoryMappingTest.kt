package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenMerchant
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.MappedCategory
import app.moneytracker.imports.zenmoney.model.MappedLabel
import app.moneytracker.imports.zenmoney.model.MappedPayee
import app.moneytracker.imports.zenmoney.model.PayeeRef
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val today = LocalDate(2026, 1, 15)
private val mapper = DefaultZenmoneyMapper()

private val baseDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(id = 1, shortTitle = "RUB")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1)),
    account = listOf(
        ZenAccount(id = "acc", title = "Wallet", type = "cash", instrument = 1, inBalance = true),
    ),
)

private val expenseTag = ZenTag(id = "tag-food", title = "Food", showOutcome = true, changed = 100)
private val expectedExpenseCategory = MappedCategory(
    zenId = "tag-food",
    parentZenId = null,
    name = "Food",
    kind = CategoryKind.EXPENSE,
    archived = false,
    color = null,
    icon = null,
    zenChanged = Instant.fromEpochSeconds(100),
)

private val twoTagsExpense = ZenTransaction(
    id = "tx-1",
    date = "2024-03-05",
    outcome = ZenAmount("10"),
    outcomeAccount = "acc",
    incomeAccount = "acc",
    outcomeInstrument = 1,
    incomeInstrument = 1,
    tag = listOf("tag-food", "tag-trip"),
)

class CategoryMappingTest {

    @Test
    fun `WHEN tag shows both income and outcome EXPECT category of both kinds`() {
        // Prepare
        val diff = baseDiff.copy(tag = listOf(expenseTag.copy(showIncome = true)))
        val expected = listOf(expectedExpenseCategory.copy(kind = CategoryKind.BOTH))

        // Do
        val actual = mapper.map(diff, emptySet(), today).categories

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag shows only income EXPECT income category`() {
        // Prepare
        val diff = baseDiff.copy(tag = listOf(expenseTag.copy(showIncome = true, showOutcome = false)))
        val expected = listOf(expectedExpenseCategory.copy(kind = CategoryKind.INCOME))

        // Do
        val actual = mapper.map(diff, emptySet(), today).categories

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag shows only outcome EXPECT expense category`() {
        // Prepare
        val diff = baseDiff.copy(tag = listOf(expenseTag))
        val expected = listOf(expectedExpenseCategory)

        // Do
        val actual = mapper.map(diff, emptySet(), today).categories

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag is archived with color and icon EXPECT archived category with color and icon`() {
        // Prepare
        val diff = baseDiff.copy(tag = listOf(expenseTag.copy(archive = true, color = 255, icon = "1013_sushi")))
        val expected = listOf(expectedExpenseCategory.copy(archived = true, color = 255, icon = "set_meal"))

        // Do
        val actual = mapper.map(diff, emptySet(), today).categories

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN child tag precedes its parent EXPECT parents first and parent linked`() {
        // Prepare
        val child = expenseTag.copy(id = "tag-child", title = "Snacks", parent = "tag-food")
        val diff = baseDiff.copy(tag = listOf(child, expenseTag))
        val expected = listOf(
            expectedExpenseCategory,
            expectedExpenseCategory.copy(zenId = "tag-child", name = "Snacks", parentZenId = "tag-food"),
        )

        // Do
        val actual = mapper.map(diff, emptySet(), today).categories

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has two tags EXPECT first as category and second as label`() {
        // Prepare
        val diff = baseDiff.copy(
            tag = listOf(expenseTag, ZenTag(id = "tag-trip", title = "Trip", archive = true, changed = 200)),
            transaction = listOf(twoTagsExpense),
        )
        val expected = Pair(
            "tag-food",
            listOf(MappedLabel(zenId = "tag-trip", name = "Trip", archived = true, zenChanged = Instant.fromEpochSeconds(200))),
        )

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(
            (result.operations.single().details as app.moneytracker.imports.zenmoney.model.MappedDetails.Expense).categoryZenId,
            result.labels,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag is only first in operations EXPECT no label for it`() {
        // Prepare
        val diff = baseDiff.copy(
            tag = listOf(expenseTag),
            transaction = listOf(twoTagsExpense.copy(tag = listOf("tag-food"))),
        )
        val expected = emptyList<MappedLabel>()

        // Do
        val actual = mapper.map(diff, emptySet(), today).labels

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merchants are unused and payee text has no merchant EXPECT only merchants listed`() {
        // Prepare
        val diff = baseDiff.copy(
            merchant = listOf(ZenMerchant(id = "m-1", title = "Corner shop", changed = 50)),
            transaction = listOf(twoTagsExpense.copy(tag = null, payee = "  Neighbor ")),
        )
        val expected = listOf(MappedPayee(PayeeRef.Merchant("m-1"), "Corner shop", Instant.fromEpochSeconds(50)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).payees

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has merchant and payee text EXPECT payee text ignored`() {
        // Prepare
        val diff = baseDiff.copy(
            merchant = listOf(ZenMerchant(id = "m-1", title = "Corner shop", changed = 50)),
            transaction = listOf(twoTagsExpense.copy(tag = null, merchant = "m-1", payee = "Neighbor")),
        )
        val expected = listOf(MappedPayee(PayeeRef.Merchant("m-1"), "Corner shop", Instant.fromEpochSeconds(50)))

        // Do
        val actual = mapper.map(diff, emptySet(), today).payees

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag has unknown icon EXPECT category without icon`() {
        // Prepare
        val diff = baseDiff.copy(tag = listOf(expenseTag.copy(icon = "9999_unknown")))
        val expected = listOf(expectedExpenseCategory)

        // Do
        val actual = mapper.map(diff, emptySet(), today).categories

        // Check
        assertEquals(expected, actual)
    }
}
