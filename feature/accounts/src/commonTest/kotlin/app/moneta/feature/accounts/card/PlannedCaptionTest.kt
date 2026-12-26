package app.moneta.feature.accounts.card

import kotlin.test.Test
import kotlin.test.assertEquals

class PlannedCaptionTest {

    @Test
    fun `WHEN there is nothing after the date EXPECT the date without a separator`() {
        // Prepare
        val expected = "16 янв 2027"

        // Do
        val actual = plannedCaption("16 янв 2027", "")

        // Check
        assertEquals(expected, actual)
    }
}
