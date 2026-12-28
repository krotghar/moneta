package app.moneta.feature.accounts.list

import app.moneta.core.model.account.AccountId
import app.moneta.feature.accounts.WideStand
import app.moneta.testing.SwingThreadRule
import androidx.compose.ui.input.key.Key
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountsTableScreenTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = WideStand()
    private var screen: AccountsStandScreen? = null
    private val ids: List<AccountId> = stand.run { listOf(stand.account("Карта"), stand.account("Наличные")) }

    @AfterTest
    fun tearDown() {
        screen?.close()
        stand.close()
    }

    private fun show(width: Int, whole: Boolean = false): AccountsStandScreen =
        AccountsStandScreen(stand, width, whole = if (whole) AccountsDetail.Card(ids[0].value.toString()) else null).also { screen = it }

    private fun card(id: AccountId) = AccountsDetail.Card(id.value.toString())

    private fun edit(id: AccountId) = AccountsDetail.Edit(id.value.toString())

    @Test
    fun `WHEN a row is clicked and E pressed EXPECT the form of that account`() {
        // Prepare
        val screen = show(1440)
        screen.clickRow("Наличные")
        val expected = edit(ids[1])

        // Do
        screen.press(Key.E)
        val actual = screen.shown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows move on a wide window EXPECT the card follows`() {
        // Prepare
        val screen = show(1440)
        screen.clickRow("Карта")
        val expected = card(ids[1])

        // Do
        screen.press(Key.DirectionDown)
        val actual = screen.shown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows move over a compact table without a card EXPECT it stays closed`() {
        // Prepare
        val screen = show(1000)
        screen.clickRow("Карта")
        screen.close(card = true)
        val expected: AccountsDetail? = null

        // Do
        screen.press(Key.DirectionDown)
        val actual = screen.shown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is clicked on a compact window EXPECT the card after the time of a double click`() {
        // Prepare
        val screen = show(1000)
        val expected = listOf(null, card(ids[0]))

        // Do
        screen.clickRow("Карта")
        val early = screen.shown
        screen.frames(40)
        val actual = listOf(early, screen.shown)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is double clicked on a compact window EXPECT its operations and no card`() {
        // Prepare
        val screen = show(1000)
        val expected = listOf<Any?>(listOf(ids[0]), null)

        // Do
        screen.clickRow("Карта")
        screen.clickRow("Карта")
        screen.frames(40)
        val actual = listOf<Any?>(screen.opened, screen.shown)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN E is pressed right after a click on a compact window EXPECT the form of the clicked account`() {
        // Prepare
        val screen = show(1000)
        screen.clickRow("Карта")
        screen.frames(40)
        screen.clickRow("Наличные")
        val expected = edit(ids[1])

        // Do
        screen.press(Key.E)
        screen.frames(40)
        val actual = screen.shown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN E is pressed over an open form EXPECT the form stays`() {
        // Prepare
        val screen = show(1440)
        screen.clickRow("Карта")
        screen.showCard(AccountsDetail.New())
        val expected = AccountsDetail.New()

        // Do
        screen.press(Key.E)
        val actual = screen.shown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is narrowed and widened again EXPECT the card back`() {
        // Prepare
        val screen = show(1440, whole = true)
        val expected = listOf(true, false, true)

        // Do
        val wide = screen.has("Открыть таблицей")
        screen.resize(390)
        val narrow = screen.has("Открыть таблицей")
        screen.resize(1440)
        val actual = listOf(wide, narrow, screen.has("Открыть таблицей"))

        // Check
        assertEquals(expected, actual)
    }
}
