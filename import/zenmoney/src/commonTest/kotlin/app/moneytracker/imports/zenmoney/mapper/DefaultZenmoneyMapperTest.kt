package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedDetails
import app.moneytracker.imports.zenmoney.model.MappedSkip
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val blankTagDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "RUB")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1)),
    account = listOf(ZenAccount(id = "acc", title = "Wallet", type = "cash", instrument = 1, inBalance = true)),
    tag = listOf(ZenTag(id = "tag-blank", title = "  ", showOutcome = true)),
    transaction = listOf(
        ZenTransaction(
            id = "tx",
            date = "2024-03-05",
            income = ZenAmount("0"),
            outcome = ZenAmount("10"),
            incomeAccount = "acc",
            outcomeAccount = "acc",
            incomeInstrument = 1,
            outcomeInstrument = 1,
            tag = listOf("tag-blank"),
        ),
    ),
)

class DefaultZenmoneyMapperTest {
    private val mapper = DefaultZenmoneyMapper()

    @Test
    fun `WHEN operation has a tag with blank title EXPECT it mapped without category`() {
        // Prepare
        val expected = MappedDetails.Expense("acc", 1000, null, null)

        // Do
        val actual = mapper.map(blankTagDiff, emptySet(), LocalDate(2026, 1, 15)).operations.single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN diff has a tag with blank title EXPECT skip recorded for category`() {
        // Prepare
        val expected = listOf(MappedSkip(EntityKind.CATEGORY, SkipReason.UNSUPPORTED_SHAPE))

        // Do
        val actual = mapper.map(blankTagDiff, emptySet(), LocalDate(2026, 1, 15)).skips

        // Check
        assertEquals(expected, actual)
    }
}
