package app.moneta.feature.update

import kotlin.test.Test
import kotlin.test.assertEquals

class HashMatchesTest {

    @Test
    fun `WHEN hashes differ only by case and edge spaces EXPECT match`() {
        // Prepare / Do
        val actual = hashMatches(" ABCDEF ", "abcdef")

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN hashes differ EXPECT no match`() {
        // Prepare / Do
        val actual = hashMatches("abcdef", "abcdee")

        // Check
        assertEquals(false, actual)
    }
}
