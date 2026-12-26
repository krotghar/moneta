package app.moneta.feature.accounts.logic

import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.USD
import app.moneta.feature.accounts.archivedCashAmd
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.depositAmdOffBudget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private fun item(account: app.moneta.core.model.account.Account) = AccountItem(
    account.id, account.name, "", "payments", Money(100, account.currency), null, !account.inBudget,
)

private fun person(n: Long) = PayeeId(Uuid.fromLongs(0, n))

private fun debt(n: Long, minor: Long, currency: app.moneta.core.model.money.CurrencyCode = AMD) =
    DebtItem(person(n), "Человек $n", Money(minor, currency), null)

private val summary = AccountsSummary(
    total = Money(200, AMD),
    inBudget = AccountGroup(Money(100, AMD), listOf(item(cashAmd))),
    offBudget = AccountGroup(Money(100, AMD), listOf(item(depositAmdOffBudget))),
    hidden = listOf(item(archivedCashAmd)),
    missingRates = emptySet(),
    ratesCaption = null,
    debts = DebtsGroup(
        Money(50, AMD), Money(0, AMD), Money(50, AMD), "", "", false,
        items = listOf(debt(1, 50), debt(1, -7, USD), debt(2, 0), debt(2, 0, USD), debt(3, 0, AMD), debt(3, 9, USD)),
    ),
)

private fun key(item: AccountItem) = accountRowKey(item.id.value.toString())

private fun key(n: Long, currency: String) = personRowPrefix(person(n).value.toString()) + currency

class AccountsTableRowsTest {

    @Test
    fun `WHEN folded groups are closed EXPECT budget, off budget, debts, folds and the total in order`() {
        // Prepare
        val expected = listOf(
            "g:budget", key(item(cashAmd)),
            "g:off", key(item(depositAmdOffBudget)),
            "g:debts", key(1, "AMD"), key(1, "USD"), key(3, "USD"),
            "g:settled", "g:hidden", "g:total",
        )

        // Do
        val actual = AccountsTableRows.of(summary, emptyMap(), hiddenShown = false, settledShown = false).map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN folded groups are open EXPECT a settled person once and the hidden account, keys unique`() {
        // Prepare
        val expected = listOf("g:settled", key(2, "AMD"), "g:hidden", key(item(archivedCashAmd)), "g:total")

        // Do
        val keys = AccountsTableRows.of(summary, emptyMap(), hiddenShown = true, settledShown = true).map { it.key }
        val actual = keys.takeLast(5)

        // Check
        assertEquals(expected to keys.size, actual to keys.toSet().size)
    }

    @Test
    fun `WHEN turnover is loading EXPECT none in the rows, and zero for an account without operations once loaded`() {
        // Prepare
        val expected = null to Turnover(0, 0)

        // Do
        fun first(turnover: Map<app.moneta.core.model.account.AccountId, Turnover>?) =
            AccountsTableRows.of(summary, turnover, false, false).filterIsInstance<AccountsTableRow.Account>().first().turnover
        val actual = first(null) to first(emptyMap())

        // Check
        assertEquals(expected, actual)
    }
}
