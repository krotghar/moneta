package app.moneta.feature.operations.recurring.logic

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
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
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
private val today = LocalDate(2026, 12, 1)

private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val card = Account(cardId, "Карта", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val deposit = Account(depositId, "Вклад", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), today, null, null, meta)
private val refs = RecurringRefs(listOf(card, deposit), emptyList(), emptyList())

private val expense = OperationDetails.Expense(cardId, 1_200_000, null, null)
private val transfer = OperationDetails.Transfer(cardId, 5_000_000, depositId, 5_000_000, null)

private val overdue = RecurringOperation(RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000071")), expense, "Коммунальные", RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1), null, meta)
private val dueToday = overdue.copy(id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000072")), comment = "Интернет", rule = RecurrenceRule(LocalDate(2026, 12, 1), null, PeriodUnit.MONTH, 1))
private val dueTomorrow = overdue.copy(id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000073")), comment = "Бассейн", rule = RecurrenceRule(LocalDate(2026, 12, 2), null, PeriodUnit.MONTH, 1))
private val dueLater = overdue.copy(id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000074")), comment = "Аренда", rule = RecurrenceRule(LocalDate(2026, 12, 10), null, PeriodUnit.MONTH, 1))
private val transferRule = overdue.copy(id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000075")), details = transfer, comment = null, rule = RecurrenceRule(LocalDate(2026, 12, 16), null, PeriodUnit.MONTH, 1))
private val finished = overdue.copy(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000076")),
    comment = "Рассрочка",
    rule = RecurrenceRule(LocalDate(2026, 10, 1), null, PeriodUnit.MONTH, 1, count = 2),
)
private val finishedHandled = setOf(OccurrenceKey(finished.id, LocalDate(2026, 10, 1)), OccurrenceKey(finished.id, LocalDate(2026, 11, 1)))
private val oneTime = overdue.copy(id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000077")), comment = "Подарок", rule = RecurrenceRule(LocalDate(2026, 12, 5), null, PeriodUnit.DAY, 1, count = 1))
private val allRules = listOf(transferRule, dueLater, finished, dueTomorrow, overdue, dueToday)

class RecurringListMapperTest {

    @Test
    fun `WHEN the category of a rule is in a group EXPECT it named without the group`() {
        // Prepare
        val group = Category(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021")), null, "Еда", CategoryKind.EXPENSE, false, false, null, null, null, meta)
        val cafe = group.copy(id = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000022")), parentId = group.id, name = "Кафе")
        val refs = RecurringRefs(listOf(card), listOf(group, cafe), emptyList())
        val rule = overdue.copy(details = expense.copy(categoryId = cafe.id))
        val expected = listOf("Кафе")

        // Do
        val actual = RecurringListMapper.map(listOf(rule), emptySet(), refs, today).active.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a one-time rule is among the rules EXPECT it is not listed`() {
        // Prepare
        val expected = listOf(overdue.id, dueToday.id) to emptyList<RecurringOperationId>()

        // Do
        val ui = RecurringListMapper.map(listOf(oneTime, dueToday, overdue), emptySet(), refs, today)
        val actual = ui.active.map { it.id } to ui.finished.map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules mapped EXPECT active ones by next date and finished ones apart`() {
        // Prepare
        val expected = listOf(overdue.id, dueToday.id, dueTomorrow.id, dueLater.id, transferRule.id) to listOf(finished.id)

        // Do
        val ui = RecurringListMapper.map(allRules, finishedHandled, refs, today)
        val actual = ui.active.map { it.id } to ui.finished.map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules mapped EXPECT next labels overdue today tomorrow date and finished`() {
        // Prepare
        val expected = listOf("ждёт с 28 ноя", "сегодня", "завтра", "10 дек", "16 дек", "завершена")

        // Do
        val ui = RecurringListMapper.map(allRules, finishedHandled, refs, today)
        val actual = (ui.active + ui.finished).map { it.next }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is a transfer EXPECT schedule only in the subtitle and the title from both accounts`() {
        // Prepare
        val expected = "Карта → Вклад" to "каждый месяц, 16-го"

        // Do
        val row = RecurringListMapper.map(listOf(transferRule), emptySet(), refs, today).active.single()
        val actual = row.title to row.subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is an expense EXPECT schedule and account in the subtitle`() {
        // Prepare
        val expected = "каждый месяц, 28-го · Карта"

        // Do
        val actual = RecurringListMapper.map(listOf(overdue), emptySet(), refs, today).active.single().subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is finished EXPECT schedule and ending in the subtitle`() {
        // Prepare
        val expected = "каждый месяц, 1-го · 2 платежа, последний 1 ноя"

        // Do
        val actual = RecurringListMapper.map(listOf(finished), finishedHandled, refs, today).finished.single().subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules mapped EXPECT schedule account and overdue of each`() {
        // Prepare
        val expected = listOf(
            Triple("каждый месяц, 28-го", "Карта", true),
            Triple("каждый месяц, 1-го", "Карта", false),
            Triple("каждый месяц, 16-го", "Карта", false),
            Triple("каждый месяц, 1-го", "Карта", false),
        )

        // Do
        val ui = RecurringListMapper.map(listOf(overdue, dueToday, transferRule, finished), finishedHandled, refs, today)
        val actual = (ui.active + ui.finished).map { Triple(it.schedule, it.account, it.overdue) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules mapped EXPECT the six nearest awaited dates with overdue ones first`() {
        // Prepare
        val expected = listOf(
            LocalDate(2026, 11, 28),
            LocalDate(2026, 12, 1),
            LocalDate(2026, 12, 2),
            LocalDate(2026, 12, 10),
            LocalDate(2026, 12, 16),
            LocalDate(2026, 12, 28),
        )

        // Do
        val actual = RecurringListMapper.map(allRules, finishedHandled, refs, today, withUpcoming = true).upcoming.map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN upcoming dates are not asked for EXPECT none computed`() {
        // Prepare
        val expected = emptyList<UpcomingUi>()

        // Do
        val actual = RecurringListMapper.map(allRules, finishedHandled, refs, today).upcoming

        // Check
        assertEquals(expected, actual)
    }
}
