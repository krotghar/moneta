package app.moneytracker.feature.operations.picker.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class TagStatsTest {

    @Test
    fun `WHEN tags built EXPECT counts by operations and archived tags skipped`() {
        // Prepare
        val expected = listOf(
            TagItem(holidayTagId, "holiday", 2),
            TagItem(workTagId, "Work", 1),
        )

        // Do
        val actual = TagStats.build(listOf(workTag, hiddenTag, holidayTag), listOf(taggedTwice, taggedOnce))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query given EXPECT tags containing it ignoring case`() {
        // Prepare
        val items = TagStats.build(listOf(workTag, holidayTag), emptyList())
        val expected = listOf(TagItem(workTagId, "Work", 0))

        // Do
        val actual = TagStats.filter(items, "wOr")

        // Check
        assertEquals(expected, actual)
    }
}
