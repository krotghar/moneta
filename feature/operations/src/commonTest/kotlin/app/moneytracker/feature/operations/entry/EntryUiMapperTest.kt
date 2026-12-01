package app.moneytracker.feature.operations.entry

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.feature.operations.entry.logic.EntryDraft
import app.moneytracker.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val date = LocalDate(2026, 11, 30)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), date, null, null, meta)
private val food = Category(foodId, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val salary = Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta)
private val data = EntryData(listOf(card), emptyList(), listOf(food, salary), emptyList(), emptyList(), emptyMap())
private val incomeDraft = EntryDraft.empty(date, cardId, null).copy(kind = EntryKind.Income)

class EntryUiMapperTest {

    @Test
    fun `WHEN income has an expense category selected EXPECT refund note under the grid`() {
        // Prepare
        val draft = incomeDraft.copy(categoryId = foodId)
        val expected = "Возврат — в конверт «Food»"

        // Do
        val actual = EntryUiMapper.ready(draft, data, false, null, date, true).refundNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has an income category selected EXPECT no refund note`() {
        // Prepare
        val draft = incomeDraft.copy(categoryId = salaryId)
        // Do
        val actual = EntryUiMapper.ready(draft, data, false, null, date, true).refundNote

        // Check
        assertNull(actual)
    }
}
