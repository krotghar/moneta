package app.moneta.app.more

import kotlin.test.Test
import kotlin.test.assertEquals

class MoreRequestsTest {
    private val requests = MoreRequests()

    @Test
    fun `WHEN a tab is asked EXPECT it waits`() {
        // Prepare
        val expected = MoreTab.Payees

        // Do
        requests.open(MoreTab.Payees)
        val actual = requests.pending.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the request is taken EXPECT it is given once`() {
        // Prepare
        requests.open(MoreTab.Currencies)
        val expected = listOf(MoreTab.Currencies, null)

        // Do
        val actual = listOf(requests.take(), requests.take())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another tab is asked before the first is taken EXPECT the last one`() {
        // Prepare
        requests.open(MoreTab.Recurring)
        val expected = MoreTab.Settings

        // Do
        requests.open(MoreTab.Settings)
        val actual = requests.take()

        // Check
        assertEquals(expected, actual)
    }
}
