package app.moneta.core.designsystem.component

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val old = listOf("a", "b")
private val new = listOf("b", "a")
private const val HOLD = 700L

@OptIn(ExperimentalCoroutinesApi::class)
class OrderFreezeTest {

    private fun TestScope.freeze(onUnfrozen: () -> Unit = {}) = OrderFreeze(old, this, HOLD, onUnfrozen)

    @Test
    fun `WHEN there is no touch and a new order comes EXPECT the new order at once`() = runTest {
        // Prepare
        val freeze = freeze()
        val expected = new

        // Do
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new order comes while a finger is down EXPECT the previous order`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.order(old)
        freeze.press()
        val expected = old

        // Do
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the press and a new order come together EXPECT the previous order`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        val expected = old

        // Do
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tap is lifted before any frame and a new order comes EXPECT the previous order`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        freeze.release()
        val expected = old

        // Do
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN less than the pause passed after the finger was lifted EXPECT the previous order`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        freeze.release()
        val expected = old

        // Do
        advanceTimeBy(HOLD - 1)
        runCurrent()
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pause is over EXPECT the latest order`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        freeze.order(new)
        freeze.release()
        val expected = new

        // Do
        advanceTimeBy(HOLD)
        runCurrent()
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pause is over EXPECT the owner is told once`() = runTest {
        // Prepare
        var calls = 0
        val freeze = freeze { calls++ }
        freeze.press()
        freeze.release()
        val expected = 1

        // Do
        advanceTimeBy(HOLD * 3)
        runCurrent()
        val actual = calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the finger comes down again within the pause EXPECT the pause counted from the new lift`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        freeze.release()
        advanceTimeBy(500)
        freeze.press()
        freeze.release()
        val expected = old

        // Do
        advanceTimeBy(500)
        runCurrent()
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thawed during a touch EXPECT latest order at once`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        freeze.order(old)
        val expected = new

        // Do
        freeze.thaw()
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thawed after release EXPECT pending unfreeze cancelled`() = runTest {
        // Prepare
        var calls = 0
        val freeze = freeze { calls++ }
        freeze.press()
        freeze.release()
        val expected = 0

        // Do
        freeze.thaw()
        advanceTimeBy(HOLD * 3)
        runCurrent()
        val actual = calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thawed and pressed again EXPECT frozen again`() = runTest {
        // Prepare
        val freeze = freeze()
        freeze.press()
        freeze.order(old)
        freeze.thaw()
        freeze.order(old)
        val expected = old

        // Do
        freeze.press()
        val actual = freeze.order(new)

        // Check
        assertEquals(expected, actual)
    }
}
