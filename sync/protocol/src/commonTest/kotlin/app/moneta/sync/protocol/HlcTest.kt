package app.moneta.sync.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val early = Hlc(1_000, 5, "node-b")
private val laterWall = Hlc(2_000, 0, "node-a")
private val laterCounter = Hlc(1_000, 6, "node-a")
private val laterNode = Hlc(1_000, 5, "node-c")
private val maxCounter = Hlc(100, 0xFFFF, "remote")

class HlcTest {

    @Test
    fun `WHEN wall differs EXPECT bigger wall is greater regardless of counter and node`() {
        // Prepare
        val expected = true

        // Do
        val actual = laterWall > early

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN wall is equal EXPECT bigger counter is greater regardless of node`() {
        // Prepare
        val expected = true

        // Do
        val actual = laterCounter > early

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN wall and counter are equal EXPECT node breaks the tie`() {
        // Prepare
        val expected = true

        // Do
        val actual = laterNode > early

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN wall clock goes backwards EXPECT now stays monotonic`() {
        // Prepare
        var wall = 1_000L
        val clock = HlcClock("dev", { wall })
        val first = clock.now()
        wall = 500L

        val expected = true

        // Do
        val actual = clock.now() > first

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN wall clock is unchanged EXPECT counter grows`() {
        // Prepare
        val clock = HlcClock("dev", { 1_000L })
        clock.now()
        val expected = Hlc(1_000, 1, "dev")

        // Do
        val actual = clock.now()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN receiving a remote stamp from the future EXPECT next now is greater than it`() {
        // Prepare
        val clock = HlcClock("dev", { 1_000L })
        val remote = Hlc(9_000, 3, "other")
        clock.receive(remote)

        // Do
        val actual = clock.now()

        // Check
        assertEquals(Hlc(9_000, 4, "dev"), actual)
    }

    @Test
    fun `WHEN receiving a remote stamp from the past EXPECT clock state does not go back`() {
        // Prepare
        val clock = HlcClock("dev", { 5_000L })
        val first = clock.now()
        clock.receive(Hlc(100, 0, "other"))

        val expected = true

        // Do
        val actual = clock.now() > first

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counter overflows EXPECT wall moves forward and counter resets`() {
        // Prepare
        val clock = HlcClock("dev", { 100L })
        clock.receive(maxCounter)
        val expected = Hlc(101, 0, "dev")

        // Do
        val actual = clock.now()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converting to string and back EXPECT same stamp with dashed node`() {
        // Prepare
        val expected = Hlc(1_700_000_000_123, 0xAB, "0a1b-2c3d")

        // Do
        val actual = Hlc.parse(expected.toString())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formatting EXPECT fixed width wall and hex counter`() {
        // Prepare
        val expected = "0000000001000-00ff-devA"

        // Do
        val actual = Hlc(1_000, 255, "devA").toString()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sorting stamps by string EXPECT same order as by compareTo`() {
        // Prepare
        val stamps = listOf(laterNode, early, Hlc(1_000, 0x10, "a"), laterWall, laterCounter, Hlc(999, 0xFFFF, "z"))
        val expected = stamps.sorted()

        // Do
        val actual = stamps.sortedBy { it.toString() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parsing a malformed string EXPECT failure`() {
        // Prepare
        val malformed = "1000-0000-dev"

        // Do + Check
        assertFailsWith<IllegalArgumentException> { Hlc.parse(malformed) }
    }
}
