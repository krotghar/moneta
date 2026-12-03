package app.moneta.feature.operations.entry.debt

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.entry.logic.AmountExpression
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val date = LocalDate(2026, 12, 2)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), date, null, null, meta)
private val offBudgetCard = card.copy(id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012")), inBudget = false)
private val accounts = listOf(card, offBudgetCard)
private val person = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val tag = TagId(Uuid.parse("00000000-0000-0000-0000-000000000051"))

private val giveDraft = DebtDraft(
    kind = DebtEntryKind.GIVE,
    personId = person,
    newPersonName = null,
    accountId = cardId,
    amount = AmountExpression.ofMinor(5_000_000, 2),
    date = date,
    categoryId = food,
    comment = "repair",
    tagIds = setOf(tag),
)
private val takeDraft = giveDraft.copy(kind = DebtEntryKind.TAKE, categoryId = null)
private val returnDraft = giveDraft.copy(kind = DebtEntryKind.RETURN, categoryId = null)

class DebtDraftTest {

    @Test
    fun `WHEN give with envelope converted EXPECT given debt in that envelope`() {
        // Prepare
        val expected = OperationInput(date, OperationDetails.Debt(cardId, 5_000_000, DebtDirection.GIVEN, person, food), "repair", setOf(tag))

        // Do
        val actual = giveDraft.toInput(accounts, person, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN take converted EXPECT received debt without category`() {
        // Prepare
        val expected = OperationInput(date, OperationDetails.Debt(cardId, 5_000_000, DebtDirection.RECEIVED, person, null), "repair", setOf(tag))

        // Do
        val actual = takeDraft.toInput(accounts, person, iOwe = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return converted and others owe EXPECT received debt`() {
        // Prepare
        val expected = DebtDirection.RECEIVED

        // Do
        val actual = (returnDraft.toInput(accounts, person, iOwe = false).details as OperationDetails.Debt).direction

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return converted and the user owes EXPECT given debt`() {
        // Prepare
        val expected = DebtDirection.GIVEN

        // Do
        val actual = (returnDraft.toInput(accounts, person, iOwe = true).details as OperationDetails.Debt).direction

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switched to take EXPECT envelope dropped`() {
        // Prepare
        val expected = takeDraft

        // Do
        val actual = giveDraft.withKind(DebtEntryKind.TAKE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same kind selected again EXPECT envelope kept`() {
        // Prepare
        val expected = giveDraft

        // Do
        val actual = giveDraft.withKind(DebtEntryKind.GIVE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no person chosen EXPECT NoPerson`() {
        // Prepare
        val draft = giveDraft.copy(personId = null, newPersonName = " ")
        val expected = DebtError.NoPerson

        // Do
        val actual = draft.validate(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new person named and no amount EXPECT NoAmount`() {
        // Prepare
        val draft = giveDraft.copy(personId = null, newPersonName = "Aram", amount = AmountExpression())
        val expected = DebtError.NoAmount

        // Do
        val actual = draft.validate(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no account chosen EXPECT NoAccount`() {
        // Prepare
        val draft = giveDraft.copy(accountId = null)
        val expected = DebtError.NoAccount

        // Do
        val actual = draft.validate(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft is complete EXPECT no error`() {
        // Prepare
        val expected: DebtError? = null

        // Do
        val actual = giveDraft.validate(accounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN give with envelope is on an off-budget account EXPECT no category stored`() {
        // Prepare
        val expected: CategoryId? = null

        // Do
        val actual = (giveDraft.copy(accountId = offBudgetCard.id).toInput(accounts, person, iOwe = false).details as OperationDetails.Debt).categoryId

        // Check
        assertEquals(expected, actual)
    }
}
