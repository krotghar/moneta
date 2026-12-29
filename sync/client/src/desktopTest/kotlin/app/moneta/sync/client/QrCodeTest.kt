package app.moneta.sync.client

import app.moneta.sync.client.web.QrCode
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pictures here were read back by an independent decoder (Core Image). */
class QrCodeTest {
    private fun picture(text: String): String? = QrCode.of(text)?.let { qr ->
        (0 until qr.size).joinToString("\n") { y -> (0 until qr.size).joinToString("") { x -> if (qr.isDark(x, y)) "#" else "." } }
    }

    private fun text(length: Int) = ("https://example.invalid/weblogin#c=ABC234" + "x".repeat(106)).take(length)

    @Test
    fun `WHEN a short text is encoded EXPECT its picture`() {
        // Do
        val actual = picture(text(13))

        // Check
        val expected = """
            #######....#..#######
            #.....#.#...#.#.....#
            #.###.#..##.#.#.###.#
            #.###.#...#.#.#.###.#
            #.###.#.###.#.#.###.#
            #.....#...#.#.#.....#
            #######.#.#.#.#######
            ..........###........
            #.#.#.#..#.#....#..#.
            #.##.....###..###...#
            .##.#.#####.##..#.###
            ...###.#.#.#....#..#.
            .##..##...#.#..#.#...
            ........###.#..##..##
            #######..#.####.#.###
            #.....#..#.....##....
            #.###.#.#..#.#...#.#.
            #.###.#..######.##.#.
            #.###.#.#.###.#.#.#.#
            #.....#..#......#..#.
            #######.#...#...##.##
        """.trimIndent()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text fills a code of each size EXPECT the pictures that were read back`() {
        // Prepare
        val expected = mapOf(14 to 974873854, 26 to 2025032126, 42 to -39753681, 62 to -465377131, 84 to -1888438018, 106 to 635303290)

        // Do
        val actual = expected.keys.associateWith { picture(text(it)).hashCode() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text is longer by a byte than a size holds EXPECT the next size, and none after the last`() {
        // Do
        val actual = listOf(14, 15, 26, 27, 42, 43, 62, 63, 84, 85, 106, 107).map { QrCode.of(text(it))?.size }

        // Check
        assertEquals(listOf(21, 25, 25, 29, 29, 33, 33, 37, 37, 41, 41, null), actual)
    }
}
