package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.imports.zenmoney.dto.ZenMerchant
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedSkip
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlin.test.Test
import kotlin.test.assertEquals

private val namedTag = ZenTag(id = "tag-named", title = "Food")
private val blankTag = ZenTag(id = "tag-blank", title = "   ")
private val namedMerchant = ZenMerchant(id = "m-named", title = "Shop")
private val blankMerchant = ZenMerchant(id = "m-blank", title = "")

private val diff = ZenmoneyDiff(
    tag = listOf(namedTag, blankTag),
    merchant = listOf(blankMerchant, namedMerchant),
)

class BlankNamesTest {

    @Test
    fun `WHEN tags and merchants have blank titles EXPECT only named ones kept`() {
        // Prepare
        val expected = Pair(listOf(namedTag), listOf(namedMerchant))

        // Do
        val result = diff.withoutBlankNames(MappingNotes())
        val actual = Pair(result.tag, result.merchant)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tags and merchants have blank titles EXPECT a skip for each`() {
        // Prepare
        val notes = MappingNotes()
        val expected = listOf(
            MappedSkip(EntityKind.CATEGORY, SkipReason.UNSUPPORTED_SHAPE),
            MappedSkip(EntityKind.PAYEE, SkipReason.UNSUPPORTED_SHAPE),
        )

        // Do
        diff.withoutBlankNames(notes)
        val actual = notes.skips

        // Check
        assertEquals(expected, actual)
    }
}
