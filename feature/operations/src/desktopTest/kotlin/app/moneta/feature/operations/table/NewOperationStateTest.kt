package app.moneta.feature.operations.table

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountOperator
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class NewOperationStateTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = TableStand()
    private val card: AccountId = stand.run { stand.account("Карта") }
    private val shop: PayeeId = stand.run { stand.payee("Магазин") }
    private val food: CategoryId = stand.run { stand.category("Кафе") }
    private val base: TableBase = stand.koin.get<OperationsTableViewModel>().let { model ->
        stand.run { model.base.filterNotNull().first { it.refs.names.payees.isNotEmpty() && it.refs.names.categories.isNotEmpty() } }
    }
    private val state = NewOperationState()
    private val entry = EntryDraft.empty(december(26), card, null).copy(amount = AmountExpression(listOf("1500")))

    @AfterTest
    fun tearDown() = stand.close()

    @Test
    fun `WHEN the expense has a payee and a category EXPECT the debt with the person and the envelope`() {
        // Prepare
        val expected = listOf("1500", "Магазин", food.value.toString(), "Чай", null)

        // Do
        state.toDebt(entry.copy(payeeId = shop, categoryId = food, comment = " Чай "), base, accountChosen = false)
        val actual = state.debt?.let { listOf(it.amount, it.person, it.categoryId, it.comment, it.accountId) }

        // Check
        assertEquals<List<String?>?>(expected, actual)
    }

    @Test
    fun `WHEN the debt is chosen again EXPECT only what was changed in between and the comment as it is now`() {
        // Prepare
        val typed = entry.copy(payeeId = shop, categoryId = food, comment = "Чай")
        state.toDebt(typed, base, accountChosen = false)
        state.toEntry(edited = true)
        val expected = listOf("", null, "", card.value.toString())

        // Do
        state.toDebt(typed.copy(comment = ""), base, accountChosen = false)
        val actual = state.debt?.let { listOf(it.person, it.categoryId, it.comment, it.accountId) }

        // Check
        assertEquals<List<String?>?>(expected, actual)
    }

    @Test
    fun `WHEN the payee and the category are taken off EXPECT the debt told which ones`() {
        // Prepare
        state.toDebt(entry.copy(payeeId = shop, categoryId = food), base, accountChosen = false)
        state.toEntry(edited = true)
        val expected = listOf("", null, "Магазин", food.value.toString())

        // Do
        state.toDebt(entry, base, accountChosen = false)
        val actual = state.debt?.let { listOf(it.person, it.categoryId, it.gonePerson, it.goneCategoryId) }

        // Check
        assertEquals<List<String?>?>(expected, actual)
    }

    @Test
    fun `WHEN a purchase is in another currency EXPECT the debt of what the account pays`() {
        // Prepare
        val purchase = entry.copy(currency = CurrencyCode("USD"), amount = AmountExpression(listOf("10")), toAmount = AmountExpression(listOf("3900")))
        val expected = "3900"

        // Do
        state.toDebt(purchase, base, accountChosen = false)
        val actual = state.debt?.amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount is stopped at a sign EXPECT the debt without it`() {
        // Prepare
        val typed = entry.copy(amount = AmountExpression(listOf("1500", ""), listOf(AmountOperator.Plus)))
        val expected = "1500"

        // Do
        state.toDebt(typed, base, accountChosen = false)
        val actual = state.debt?.amount

        // Check
        assertEquals(expected, actual)
    }
}
