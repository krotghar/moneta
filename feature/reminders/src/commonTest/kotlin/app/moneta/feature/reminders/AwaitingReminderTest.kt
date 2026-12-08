package app.moneta.feature.reminders

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val yerevan = TimeZone.of("Asia/Yerevan")
private val today = LocalDate(2026, 12, 8)
private val tomorrow = LocalDate(2026, 12, 9)
private val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000ff")))
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val unknownAccountId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a9"))
private val card = Account(cardId, "Карта", AccountType.CARD, amd, true, false, Money(0, amd), LocalDate(2026, 1, 1), null, null, meta)
private val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1"))
private val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c2"))
private val food = Category(foodId, null, "Продукты", CategoryKind.EXPENSE, false, false, 0, "shopping_cart", null, meta)
private val salary = Category(salaryId, null, "Зарплата", CategoryKind.INCOME, false, false, 1, "payments", null, meta)
private val lookup = PlannedLookup.of(listOf(card), listOf(food, salary), emptyList())

private fun ruleId(n: Int) = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-0000000000e$n"))
private val groceries = RecurringOperation(ruleId(1), OperationDetails.Expense(cardId, 1_500_000, foodId, null), null, OneTimePlan.rule(today), null, meta)
private val pay = groceries.copy(id = ruleId(2), details = OperationDetails.Income(cardId, 30_000_000, salaryId, null))
private val market = groceries.copy(id = ruleId(3), details = OperationDetails.Expense(cardId, 250_000, foodId, null))
private val shop = groceries.copy(id = ruleId(4), details = OperationDetails.Expense(cardId, 90_000, foodId, null))
private val orphan = groceries.copy(id = ruleId(5), details = OperationDetails.Expense(unknownAccountId, 10_000, foodId, null))

private val awaitingOne = listOf(PlannedOccurrence(groceries, today))
private val awaitingFour = listOf(groceries, pay, market, shop).map { PlannedOccurrence(it, today) }

class AwaitingReminderTest {

    @Test
    fun `WHEN nothing waits or reminders are off EXPECT no notification`() {
        // Prepare
        val expected = listOf(false, false)

        // Do
        val actual = listOf(
            AwaitingReminder.shouldNotify(enabled = true, today, emptyList(), lastShown = null),
            AwaitingReminder.shouldNotify(enabled = false, today, awaitingOne, lastShown = null),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same set was already shown today EXPECT no repeat, but a new set or a new day is shown`() {
        // Prepare
        val shown = AwaitingReminder.stamp(today, awaitingOne)
        val expected = listOf(false, true, true)

        // Do
        val actual = listOf(
            AwaitingReminder.shouldNotify(enabled = true, today, awaitingOne, shown),
            AwaitingReminder.shouldNotify(enabled = true, today, awaitingFour, shown),
            AwaitingReminder.shouldNotify(enabled = true, tomorrow, awaitingOne, shown),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN four operations wait EXPECT count in the title, three lines and the rest`() {
        // Prepare
        val expected = ReminderText(
            title = "Ждут подтверждения: 4",
            lines = listOf(
                "Продукты · ${formatAmount(Money(1_500_000, amd), AmountSign.Minus)}",
                "Зарплата · ${formatAmount(Money(30_000_000, amd), AmountSign.Plus)}",
                "Продукты · ${formatAmount(Money(250_000, amd), AmountSign.Minus)}",
            ),
            more = "и ещё 1",
        )

        // Do
        val actual = AwaitingReminder.text(awaitingFour, today, lookup)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account of an awaited rule is unknown EXPECT it is counted without a line`() {
        // Prepare
        val expected = ReminderText(
            title = "Ждут подтверждения: 2",
            lines = listOf("Продукты · ${formatAmount(Money(1_500_000, amd), AmountSign.Minus)}"),
            more = "и ещё 1",
        )

        // Do
        val actual = AwaitingReminder.text(awaitingOne + PlannedOccurrence(orphan, today), today, lookup)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next reminder time is counted in Yerevan EXPECT the coming 10 00, tomorrow once it passed, across the year end`() {
        // Prepare
        val expected = listOf(1.hours, 24.hours, 18.hours + 30.minutes, 10.hours + 1.minutes)

        // Do
        val actual = listOf(
            LocalDateTime(2026, 12, 8, 9, 0),
            LocalDateTime(2026, 12, 8, 10, 0),
            LocalDateTime(2026, 12, 8, 15, 30),
            LocalDateTime(2026, 12, 31, 23, 59),
        ).map { AwaitingReminder.delayToNext(it.toInstant(yerevan), yerevan) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN permission moment is checked EXPECT yes for awaited or future one-time, no for nothing or already posted ahead`() {
        // Prepare
        val future = groceries.copy(rule = OneTimePlan.rule(tomorrow))
        val postedAhead = setOf(OccurrenceKey(future.id, tomorrow))
        val expected = listOf(true, true, false, false)

        // Do
        val actual = listOf(
            PlannedView(today, listOf(groceries), emptySet(), awaitingOne),
            PlannedView(today, listOf(future), emptySet(), listOf(PlannedOccurrence(future, tomorrow))),
            PlannedView(today, emptyList(), emptySet(), emptyList()),
            PlannedView(today, listOf(future), postedAhead, emptyList()),
        ).map(AwaitingReminder::wantsPermission)

        // Check
        assertEquals(expected, actual)
    }
}
