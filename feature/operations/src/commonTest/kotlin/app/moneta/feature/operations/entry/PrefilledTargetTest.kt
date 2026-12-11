package app.moneta.feature.operations.entry

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val accountUuid = Uuid.parse("00000000-0000-0000-0000-0000000000c1")
private val prefillRoute = OperationEditorRoute(
    prefillAccountId = accountUuid.toString(),
    prefillKind = "INCOME",
    prefillAmountMinor = 5_000_000,
    prefillDate = "2026-11-25",
    prefillComment = "SALARY",
    prefillOriginalAmountMinor = 799,
    prefillOriginalCurrency = "USD",
)

class PrefilledTargetTest {

    @Test
    fun `WHEN route has all prefill fields EXPECT the target with the original amount`() {
        // Prepare
        val expected = EntryTarget.Prefilled(
            AccountId(accountUuid), EntryKind.Income, 5_000_000, LocalDate(2026, 11, 25), "SALARY", Money(799, CurrencyCode("USD")),
        )

        // Do
        val actual = prefilledTarget(prefillRoute)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind is not known EXPECT no target`() {
        // Prepare
        val route = prefillRoute.copy(prefillKind = "TRANSFER")

        // Do
        val actual = prefilledTarget(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the date does not parse EXPECT no target`() {
        // Prepare
        val route = prefillRoute.copy(prefillDate = "25.11.2026")

        // Do
        val actual = prefilledTarget(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the amount is not positive EXPECT no target`() {
        // Prepare
        val route = prefillRoute.copy(prefillAmountMinor = 0)

        // Do
        val actual = prefilledTarget(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN route has only a kind EXPECT a new operation starting on that kind`() {
        // Prepare
        val routes = listOf("EXPENSE", "INCOME", "TRANSFER", "DEBT").map { OperationEditorRoute(prefillKind = it) }
        val expected = listOf(EntryKind.Expense, EntryKind.Income, EntryKind.Transfer, null)

        // Do
        val actual = routes.map(::startKind)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN route has the kind with an amount EXPECT no start kind`() {
        // Prepare
        val route = prefillRoute

        // Do
        val actual = startKind(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN route edits an operation with a kind EXPECT no start kind`() {
        // Prepare
        val route = OperationEditorRoute(operationId = accountUuid.toString(), prefillKind = "INCOME")

        // Do
        val actual = startKind(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN route has the kind and an account without an amount EXPECT that account`() {
        // Prepare
        val route = OperationEditorRoute(prefillKind = "EXPENSE", prefillAccountId = accountUuid.toString())
        val expected = AccountId(accountUuid)

        // Do
        val actual = startAccount(route)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account id does not parse EXPECT no start account`() {
        // Prepare
        val route = OperationEditorRoute(prefillKind = "EXPENSE", prefillAccountId = "not-a-uuid")

        // Do
        val actual = startAccount(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN route has the account with an amount EXPECT no start account`() {
        // Prepare
        val route = prefillRoute

        // Do
        val actual = startAccount(route)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN transfer route has a receiving account EXPECT that account as the receiving one`() {
        // Prepare
        val route = OperationEditorRoute(prefillKind = "TRANSFER", prefillToAccountId = accountUuid.toString())
        val expected = AccountId(accountUuid)

        // Do
        val actual = startToAccount(route)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense route has a receiving account EXPECT no receiving account`() {
        // Prepare
        val route = OperationEditorRoute(prefillKind = "EXPENSE", prefillToAccountId = accountUuid.toString())

        // Do
        val actual = startToAccount(route)

        // Check
        assertNull(actual)
    }
}
