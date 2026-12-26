package app.moneta.app.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import app.moneta.core.designsystem.component.MtSidebarSync
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.accounts.logic.AccountGroup
import app.moneta.feature.accounts.logic.AccountItem
import app.moneta.feature.accounts.logic.AccountsSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val loan = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002"))
private val closed = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000003"))

private fun item(id: AccountId, name: String, minor: Long, neutral: Boolean = false) =
    AccountItem(id, name, "", "credit_card", Money(minor, AMD), null, offBudgetLabel = false, neutralBalance = neutral)

private class OpenedRoutes : Navigator {
    val opened = mutableListOf<Route>()

    override fun navigateTo(route: Route) {
        opened += route
    }

    override fun navigateBack() = error("unexpected")
}

class ShellSidebarTest {
    private val summary = AccountsSummary(
        total = Money(-500, AMD),
        inBudget = AccountGroup(Money(-500, AMD), listOf(item(card, "Card", -500), item(loan, "Loan", -900, neutral = true))),
        offBudget = AccountGroup(Money(0, AMD), emptyList()),
        hidden = listOf(item(closed, "Closed", 100)),
        missingRates = emptySet(),
        ratesCaption = null,
    )

    @Test
    fun `WHEN accounts are shown EXPECT no hidden ones and no empty block`() {
        // Prepare
        val expected = listOf("В бюджете" to listOf("Card", "Loan"))

        // Do
        val actual = sidebarGroups(summary, null) {}.map { group -> group.title to group.accounts.map { it.name } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balances are negative EXPECT red except the loan and the chosen account marked`() {
        // Prepare
        val expected = listOf(true to true, false to false)

        // Do
        val actual = sidebarGroups(summary, card) {}.single().accounts.map { it.negative to it.selected }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section changes EXPECT sync opens in the section open now`() {
        // Prepare
        val first = OpenedRoutes()
        val second = OpenedRoutes()
        val navigator = mutableStateOf<Navigator>(first)
        val state = SyncButtonState(SyncButtonKind.Done, "cloud_done", null, "tooltip", "description")
        var sync: MtSidebarSync? = null
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            val current by navigator
            sync = rememberSidebarSync(state, current)
        }
        scene.render(0)
        navigator.value = second
        scene.render(16_000_000)
        val expected = 0 to 1

        // Do
        sync?.onClick?.invoke()
        val actual = first.opened.size to second.opened.size
        scene.close()

        // Check
        assertEquals(expected, actual)
    }
}
