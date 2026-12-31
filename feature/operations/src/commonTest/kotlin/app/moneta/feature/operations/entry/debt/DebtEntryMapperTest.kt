package app.moneta.feature.operations.entry.debt

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.logic.AmountExpression
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 2)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val personId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val person = Payee(personId, "Арам", null, meta)

private fun categoryOf(n: Long, name: String) =
    Category(CategoryId(Uuid.fromLongs(0, n)), null, name, CategoryKind.EXPENSE, false, false, null, null, null, meta)

private val food = categoryOf(21, "Еда")
private val taxi = categoryOf(22, "Такси")
private val fun1 = categoryOf(23, "Развлечения")
private val categories = listOf(food, taxi, fun1)

private fun expenseIn(n: Long, category: Category) = Operation(
    OperationId(Uuid.fromLongs(0, n)), today, OperationDetails.Expense(cardId, 100, category.id, null),
    null, emptySet(), null, null, null, meta,
)

private fun givenIn(n: Long, category: Category) = Operation(
    OperationId(Uuid.fromLongs(0, n)), today, OperationDetails.Debt(cardId, 100, DebtDirection.GIVEN, personId, category.id),
    null, emptySet(), null, null, null, meta,
)

private val usage = listOf(
    expenseIn(61, food), expenseIn(62, food), expenseIn(63, food),
    givenIn(64, fun1), givenIn(65, fun1), givenIn(66, taxi),
)
private val data = DebtEntryData(listOf(card), usage, categories, listOf(person))

private val giveDraft = DebtDraft(DebtEntryKind.GIVE, personId, null, cardId, AmountExpression.ofMinor(1_000, 2), today, null)

private val rule = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(0, 99)),
    OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, personId),
    null,
    RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1),
    null,
    meta,
)

private val editedGive = Operation(
    OperationId(Uuid.fromLongs(0, 71)), today, OperationDetails.Debt(cardId, 80_000, DebtDirection.GIVEN, personId),
    null, emptySet(), null, null, null, meta,
)
private val earlierReturn = Operation(
    OperationId(Uuid.fromLongs(0, 72)), today, OperationDetails.Debt(cardId, 3_000, DebtDirection.RECEIVED, personId),
    null, emptySet(), null, null, null, meta,
)
private val editData = DebtEntryData(listOf(card), listOf(editedGive, earlierReturn), categories, listOf(person))
private val editDraft = giveDraft.copy(amount = AmountExpression.ofMinor(80_000, 2))

private fun readyEdit(draft: DebtDraft) =
    DebtEntryMapper.ready(draft, editData, true, editedGive.id, null, today, false, false)

private fun ready(draft: DebtDraft, post: DebtPostContext? = null) =
    DebtEntryMapper.ready(draft, data, false, null, null, today, true, false, post)

class DebtEntryMapperTest {

    @Test
    fun `WHEN envelope is offered EXPECT no category then the two most used in given debts`() {
        // Prepare
        val expected = listOf(EntryUiMapper.NO_CATEGORY_KEY, fun1.id.value.toString(), taxi.id.value.toString())

        // Do
        val actual = ready(giveDraft).envelope!!.items.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen envelope is outside the top EXPECT it first after no category`() {
        // Prepare
        val expected = listOf(EntryUiMapper.NO_CATEGORY_KEY, food.id.value.toString(), fun1.id.value.toString())

        // Do
        val actual = ready(giveDraft.copy(categoryId = food.id)).envelope!!.items.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is taken EXPECT no envelope`() {
        // Prepare
        val expected: DebtEnvelopeUi? = null

        // Do
        val actual = ready(giveDraft.copy(kind = DebtEntryKind.TAKE)).envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount differs from the rule EXPECT the switch visible`() {
        // Prepare
        val expected = true

        // Do
        val actual = ready(giveDraft.copy(amount = AmountExpression.ofMinor(2_500, 2)), DebtPostContext(rule, today, false)).post!!.switchVisible

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount equals the rule EXPECT the switch hidden`() {
        // Prepare
        val expected = false

        // Do
        val actual = ready(giveDraft, DebtPostContext(rule, today, false)).post!!.switchVisible

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt stays on its side EXPECT what stands at the left and what it becomes at the right`() {
        // Prepare
        val expected = listOf(DebtFooter("Мне должны 3\u00A0֏", "станет 13\u00A0֏"), DebtFooter("Мне должны 3\u00A0֏", "Останется 2\u00A0֏"))
        val returned = giveDraft.copy(kind = DebtEntryKind.RETURN, amount = AmountExpression.ofMinor(100, 2))

        // Do
        val actual = listOf(ready(giveDraft).footer, ready(returned).footer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt changes its side or there was none EXPECT one phrase`() {
        // Prepare
        val expected = listOf(DebtFooter("Взаимозачёт: я должен 7\u00A0֏"), DebtFooter("Станет: мне должны 10\u00A0֏"))
        val noDebts = DebtEntryData(listOf(card), emptyList(), categories, listOf(person))

        // Do
        val actual = listOf(
            ready(giveDraft.copy(kind = DebtEntryKind.TAKE)).footer,
            DebtEntryMapper.ready(giveDraft, noDebts, false, null, null, today, true, false).footer,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is typed EXPECT only what stands`() {
        // Prepare
        val expected = DebtFooter("Мне должны 3\u00A0֏")

        // Do
        val actual = ready(giveDraft.copy(amount = AmountExpression())).footer

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is edited EXPECT the standing saldo and the one the edit leads to`() {
        // Prepare
        val expected = listOf(DebtFooter("Мне должны 770\u00A0֏", "станет 770\u00A0֏"), DebtFooter("Мне должны 770\u00A0֏", "станет 270\u00A0֏"))

        // Do
        val actual = listOf(editDraft, editDraft.copy(amount = AmountExpression.ofMinor(30_000, 2))).map { readyEdit(it).footer }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is edited EXPECT current saldo with the edited operation as the meta`() {
        // Prepare
        val expected = "Мне должны 770\u00A0֏"

        // Do
        val actual = readyEdit(editDraft).amount.labelEnd

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is edited with the same amount EXPECT hint with the same saldo`() {
        // Prepare
        val expected = "Станет: мне должны 770\u00A0֏"

        // Do
        val actual = readyEdit(editDraft).hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited debt amount is lowered EXPECT hint with the saldo it leads to`() {
        // Prepare
        val expected = "Станет: мне должны 270\u00A0֏"

        // Do
        val actual = readyEdit(editDraft.copy(amount = AmountExpression.ofMinor(30_000, 2))).hint

        // Check
        assertEquals(expected, actual)
    }
}
