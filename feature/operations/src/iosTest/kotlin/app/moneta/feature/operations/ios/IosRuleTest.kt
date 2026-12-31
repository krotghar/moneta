package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.MoneyCarry
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RuleAmounts
import app.moneta.feature.operations.recurring.RuleFormData
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val today = LocalDate(2026, 12, 29)
private val moment = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val meta = RecordMeta(moment, moment, null, AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")))
private val AMD = CurrencyCode("AMD")
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val card = Account(cardId, "Карта", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)

class IosRuleTest {

    private fun ready(amount: AmountExpression, isEdit: Boolean = true) = RecurringFormUiState.Ready(
        form = RecurringFormState.new(today, cardId).copy(amount = amount),
        data = RuleFormData(listOf(card), emptyList(), emptyList()),
        isEdit = isEdit,
        title = "Аренда",
        today = today,
        keypadVisible = false,
        dirty = false,
        typed = emptyMap(),
    )

    private val rent = AmountExpression.ofMinor(22_000_000, 2)

    private fun opened(amount: AmountExpression) = RuleAmounts(amount, AmountExpression(), AmountSlot.From, null, MoneyCarry(), emptyMap())

    @Test
    fun `WHEN no amount is typed EXPECT the sheet not done`() {
        // Prepare
        val expected = listOf(false, false, true)

        // Do
        val actual = listOf(AmountExpression(), AmountExpression.ofMinor(0, 2), rent).map { ready(it).amountReady() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet opened on an amount EXPECT it named as the one before`() {
        // Prepare
        val expected = "было ${formatAmount(22_000_000, AMD, AmountSign.None)}"

        // Do
        val actual = ready(rent).was(opened(rent), AmountSlot.From)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet opened on no amount EXPECT nothing before`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = ready(rent).was(opened(AmountExpression()), AmountSlot.From)

        // Check
        assertEquals(expected, actual)
    }
}
