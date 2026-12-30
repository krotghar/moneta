package app.moneta.core.designsystem.component

import androidx.compose.ui.Modifier
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class MtSkeletonTest {
    @get:Rule
    val swing = SwingThreadRule()

    private fun screen(still: Boolean) = TestScreen(400, 600) { SkeletonScreen(SkeletonKind.Rows, Modifier, still) }

    /** Two frames half a second apart, with the skeleton on the screen. */
    private fun frames(still: Boolean): Pair<ByteArray, ByteArray> = screen(still).use {
        it.advance(300)
        it.picture() to it.picture(500)
    }

    @Test
    fun `WHEN less than 300 ms have passed EXPECT no skeleton`() {
        // Prepare
        val expected = 0

        // Do
        val actual = screen(still = false).use {
            it.advance(299)
            it.count("Загрузка")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 300 ms have passed EXPECT one label of loading`() {
        // Prepare
        val expected = 1

        // Do
        val actual = screen(still = false).use {
            it.advance(300)
            it.count("Загрузка")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN animation is off EXPECT the frames not changing`() {
        // Prepare
        val (first, second) = frames(still = true)

        // Do
        val expected = first
        val actual = second

        // Check
        assertContentEquals(expected, actual)
    }

    @Test
    fun `WHEN animation is on EXPECT the glint moving`() {
        // Prepare
        val (first, second) = frames(still = false)

        // Do
        val actual = first.contentEquals(second)

        // Check
        assertFalse(actual)
    }
}
