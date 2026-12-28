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
import app.moneta.feature.accounts.logic.AccountGroup
import app.moneta.feature.accounts.logic.AccountItem
import app.moneta.feature.accounts.logic.AccountsSummary
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val loan = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002"))
private val closed = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000003"))

private fun item(id: AccountId, name: String, minor: Long, neutral: Boolean = false) =
    AccountItem(id, name, "", "credit_card", Money(minor, AMD), null, offBudgetLabel = false, neutralBalance = neutral)

class ShellSidebarTest {
    @get:Rule
    val swing = SwingThreadRule()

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
    fun `WHEN the click changes EXPECT the line made before runs the new one`() {
        // Prepare
        var first = 0
        var second = 0
        val onClick = mutableStateOf({ first += 1 })
        val state = SyncButtonState(SyncButtonKind.Done, "cloud_done", null, "tooltip", "description")
        var sync: MtSidebarSync? = null
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            val current by onClick
            sync = rememberSidebarSync(state, current)
        }
        scene.render(0)
        onClick.value = { second += 1 }
        scene.render(16_000_000)
        val expected = 0 to 1

        // Do
        sync?.onClick?.invoke()
        val actual = first to second
        scene.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the connection is lost and a retry runs EXPECT a red line without the spinner`() {
        // Prepare
        val state = SyncButtonState(SyncButtonKind.Running, "sync", null, "tooltip", "description", offline = true)
        var sync: MtSidebarSync? = null
        val scene = ImageComposeScene(100, 100, Density(1f)) { sync = rememberSidebarSync(state) {} }
        val expected = true to false

        // Do
        scene.render(0)
        val actual = sync?.error to sync?.busy
        scene.close()

        // Check
        assertEquals(expected, actual)
    }
}
