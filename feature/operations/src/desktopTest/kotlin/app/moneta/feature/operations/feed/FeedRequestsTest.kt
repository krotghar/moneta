package app.moneta.feature.operations.feed

import app.moneta.core.model.account.AccountId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val cash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002"))

class FeedRequestsTest {

    @Test
    fun `WHEN a new operation is asked before the feed is there EXPECT it waits and is taken once`() {
        // Prepare
        val requests = FeedRequests()
        requests.newOperation()
        val expected = listOf(true, true, false)

        // Do
        val actual = listOf(requests.newOperationPending.value, requests.takeNewOperation(), requests.takeNewOperation())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another account is toggled EXPECT it replaces the chosen one`() {
        // Prepare
        val requests = FeedRequests()
        requests.toggleAccount(card)
        val expected = cash

        // Do
        requests.toggleAccount(cash)
        val actual = requests.account.value

        // Check
        assertEquals(expected, actual)
    }
}
