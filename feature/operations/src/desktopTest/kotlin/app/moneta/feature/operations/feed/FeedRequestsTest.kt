package app.moneta.feature.operations.feed

import kotlin.test.assertNull
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val cash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002"))

private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000003"))
private val december = YearMonth(2026, 12)

class FeedRequestsTest {

    @Test
    fun `WHEN a new operation is asked before the feed is there EXPECT it waits and is taken once`() {
        // Prepare
        val requests = FeedRequests()
        requests.newOperation()
        val expected = listOf(NewOperation.Form, NewOperation.Form, null)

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

    @Test
    fun `WHEN a new app screen appears EXPECT it starts without the account filter`() {
        // Prepare
        val requests = FeedRequests()
        requests.enterScreen("old")
        requests.selectAccount(card)

        // Do
        requests.enterScreen("new")
        val actual = requests.account.value

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the old screen goes after the new one appeared EXPECT the new filter kept`() {
        // Prepare
        val requests = FeedRequests()
        requests.enterScreen("old")
        requests.enterScreen("new")
        requests.selectAccount(card)
        val expected = card

        // Do
        requests.leaveScreen("old")
        val actual = requests.account.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the screen is gone for good EXPECT no account filter left`() {
        // Prepare
        val requests = FeedRequests()
        requests.enterScreen("only")
        requests.selectAccount(card)

        // Do
        requests.leaveScreen("only")
        val actual = requests.account.value

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN a category is asked before the feed is there EXPECT it waits and is taken once`() {
        // Prepare
        val requests = FeedRequests()
        requests.openCategory(food, december)
        val expected = listOf(food to december, null)

        // Do
        val actual = listOf(requests.takeCategory(), requests.takeCategory()).map { request -> request?.let { it.categoryId to it.month } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same category is asked again EXPECT it to wait again`() {
        // Prepare
        val requests = FeedRequests()
        requests.openCategory(food, december)
        requests.takeCategory()
        val expected = food

        // Do
        requests.openCategory(food, december)
        val actual = requests.categoryPending.value?.categoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the screen changes or is gone EXPECT no category left`() {
        // Prepare
        val replaced = FeedRequests().apply {
            enterScreen("old")
            openCategory(food, december)
        }
        val gone = FeedRequests().apply {
            enterScreen("only")
            openCategory(food, december)
        }
        val expected = listOf<CategoryRequest?>(null, null)

        // Do
        replaced.enterScreen("new")
        gone.leaveScreen("only")
        val actual = listOf(replaced.categoryPending.value, gone.categoryPending.value)

        // Check
        assertEquals(expected, actual)
    }
}
