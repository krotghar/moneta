package app.moneta.core.designsystem.format

import kotlin.test.Test
import kotlin.test.assertEquals

class AmountInputTest {

    @Test
    fun `WHEN spaces separate thousands or stand around signs EXPECT them dropped`() {
        // Prepare
        val expected = mapOf(
            "15000" to "15000",
            " 45 000 " to "45000",
            "1 234 567,50" to "1234567,50",
            "11\u2006\u2060000" to "11000",
            "1\u00A0234\u00A0֏" to "1234֏",
            "11000\n" to "11000",
            "\t11000\t" to "11000",
            "+ 5 000" to "+5000",
            "1 500 + 20 - 1 000" to "1500+20-1000",
            "30000 / 2" to "30000/2",
            "45 000 ֏" to "45000֏",
            "45\u2006\u2060000\u00A0֏" to "45000֏",
            "10 000+5 000*2" to "10000+5000*2",
            "10 000 − 5 000 ÷ 2 × 3 – 1" to "10000−5000÷2×3–1",
            "" to "",
        )

        // Do
        val actual = expected.keys.associateWith { ungroupAmount(it) }

        // Check
        assertEquals<Map<String, String?>>(expected, actual)
    }

    @Test
    fun `WHEN several numbers are pasted EXPECT none of them`() {
        // Prepare
        val texts = listOf(
            "11000\t12000", "11000\n12000", "11000\r\n12000", "11000 12000", "11000 000", "500\t300", "500\n300",
            "1 2", "12 34 567", "1 000 00", "1 000 0000", "1000 000 000", "11\u2006\u206000", "1  000", "5+11000 12000",
            "11000\n+5000", "500\n+300", "500\t+300", "1234 567", "45 00", "4500 000", "45,5 000", "45.5 000", "1 000,50 2", "1 000,50 200",
        )
        val expected = emptyList<String>()

        // Do
        val actual = texts.filter { ungroupAmount(it) != null }

        // Check
        assertEquals(expected, actual)
    }
}
