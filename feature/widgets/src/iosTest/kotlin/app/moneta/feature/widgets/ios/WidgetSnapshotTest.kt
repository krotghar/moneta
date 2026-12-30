package app.moneta.feature.widgets.ios

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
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
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.widgets.AccountLine
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.stringWithContentsOfFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val today = LocalDate(2026, 12, 30)
private val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.random()))
private val food = CategoryId(Uuid.random())
private val cafe = CategoryId(Uuid.random())
private val cat = CategoryId(Uuid.random())
private val salary = CategoryId(Uuid.random())
private val categories = listOf(
    Category(food, null, "Еда", CategoryKind.EXPENSE, false, false, 0, "restaurant", null, meta),
    Category(cafe, food, "Кафе", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(cat, null, "Кот", CategoryKind.EXPENSE, false, false, 1, "pets", null, meta),
    Category(salary, null, "Зарплата", CategoryKind.INCOME, false, false, null, null, null, meta),
)
private val card = AccountLine(AccountId(Uuid.random()), "Карта", AccountType.CARD, Money(-150_050, AMD))

private val loan = AccountLine(AccountId(Uuid.random()), "Кредит", AccountType.LOAN, Money(-500_000, AMD))

private fun figure(drams: Long, lines: List<BreakdownLine> = emptyList()) = Figure(Money(drams * 100, AMD), lines)

private fun expense(category: CategoryId) =
    BreakdownLine.OperationLine(OperationId(Uuid.random()), today, OperationKind.EXPENSE, card.id, category, Money(-100, AMD), null, Money(-100, AMD))

private fun envelope(id: CategoryId, left: Long, spent: Long, expenses: Int = 0) =
    Envelope(id, figure(0), figure(left + spent), figure(-spent, List(expenses) { expense(id) }), figure(left), figure(0))

private fun ready(month: YearMonth, free: Long, vararg envelopes: Envelope) =
    BudgetSnapshot.Ready(BudgetMonth.Active(month, AMD, december, figure(free), envelopes.toList(), emptyList()))

private fun snapshot(current: BudgetSnapshot, next: BudgetSnapshot = ready(january, 0)) = widgetSnapshotOf(today, current, next, categories, listOf(card), listOf(loan))

private fun String.plain() = filter { it != '\u2006' && it != '\u2060' }.replace('\u00A0', ' ')

class WidgetSnapshotTest {
    @Test
    fun `WHEN the month ends in two days EXPECT the days of the next month with its own numbers`() {
        // Prepare
        val current = ready(december, 10, envelope(cat, 300, 700))
        val next = ready(january, 25, envelope(cat, 310, 0))

        // Do
        val actual = snapshot(current, next)

        // Check
        assertEquals(33, actual.days.size)
        assertEquals(listOf(0, 0, 1), actual.days.take(3).map { it.month })
        assertEquals(listOf("300 ֏", "300 ֏", "310 ֏"), actual.days.take(3).map { it.pace?.left?.plain() })
        assertEquals("1 из 31 дня", actual.days[2].pace?.days)
        assertEquals(listOf("10 ֏", "25 ֏"), actual.months.map { it.free?.plain() })
        // The midnight in Yerevan.
        assertEquals(Instant.parse("2026-12-29T20:00:00Z").epochSeconds, actual.days.first().from)
        assertEquals(Instant.parse("2027-01-31T20:00:00Z").epochSeconds, actual.until)
    }

    @Test
    fun `WHEN more is laid out than there is EXPECT the lack without a minus`() {
        // Do
        val actual = snapshot(ready(december, -500, envelope(cafe, -1_200, 2_000))).months.first()

        // Check
        assertEquals(true, actual.lacking)
        assertEquals("500 ֏", actual.free?.plain())
        assertEquals("1200 ֏", actual.overspent?.plain())
        assertEquals("Не хватает 500 драмов, перерасход 1200 драмов", actual.spoken.replace('\u00A0', ' '))
    }

    @Test
    fun `WHEN an envelope is overspent EXPECT its minus and an empty level`() {
        // Do
        val actual = snapshot(ready(december, 0, envelope(cafe, -1_200, 2_000), envelope(cat, 25, 75))).months.first().left

        // Check
        assertEquals(listOf(true, false), listOf(cafe, cat).map { actual.getValue(it.value.toString()).over })
        assertEquals(listOf("\u22121200 ֏", "25 ֏"), listOf(cafe, cat).map { actual.getValue(it.value.toString()).amount.plain() })
        assertEquals(listOf("\u22121,2к", "25"), listOf(cafe, cat).map { actual.getValue(it.value.toString()).short })
        assertEquals(listOf(0f, 0.25f), listOf(cafe, cat).map { actual.getValue(it.value.toString()).level })
    }

    @Test
    fun `WHEN categories have groups EXPECT envelopes without the groups and the incomes`() {
        // Do
        val actual = snapshot(ready(december, 0, envelope(cafe, 1, 1, expenses = 1), envelope(cat, 1, 1, expenses = 3)))

        // Check
        assertEquals(listOf("Кафе" to "Еда", "Кот" to null), actual.envelopes.map { it.name to it.group })
        assertEquals(listOf(cat, cafe).map { it.value.toString() }, actual.favorites)
        assertEquals(setOf(cafe, cat).map { it.value.toString() }.toSet(), actual.months.first().left.keys)
    }

    @Test
    fun `WHEN the budget is not started EXPECT no numbers but the accounts`() {
        // Prepare
        val none = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)

        // Do
        val actual = snapshot(none, none)

        // Check
        assertNull(actual.months.first().free)
        assertEquals("Бюджет не начат", actual.months.first().spoken)
        assertEquals(listOf(null), actual.days.map { it.pace }.distinct())
        assertEquals(listOf("\u22121500,50 ֏" to "••• ֏"), actual.accounts.map { it.balance.plain() to it.hidden.plain() })
    }

    @Test
    fun `WHEN a card and a loan are below zero EXPECT the alarm of the card only`() {
        // Do
        val actual = snapshot(ready(december, 0))

        // Check
        assertEquals(listOf("Карта" to true), actual.accounts.map { it.name to it.negative })
        assertEquals(listOf("Кредит" to false), actual.outside.map { it.name to it.negative })
    }

    @Test
    fun `WHEN accounts are archived or in the budget EXPECT only the others outside`() {
        // Prepare
        val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.random()))
        val deposit = Account(AccountId(Uuid.random()), "Вклад", AccountType.DEPOSIT, AMD, false, false, Money(700, AMD), LocalDate(2026, 1, 1), null, null, meta)
        val accounts = listOf(deposit, deposit.copy(id = AccountId(Uuid.random()), archived = true), deposit.copy(id = AccountId(Uuid.random()), inBudget = true))

        // Do
        val actual = outsideLinesOf(accounts, emptyList())

        // Check
        assertEquals(listOf(AccountLine(deposit.id, "Вклад", AccountType.DEPOSIT, Money(700, AMD))), actual)
    }

    @OptIn(ExperimentalForeignApi::class)
    @Test
    fun `WHEN written twice EXPECT the last text out of the backups`() {
        // Prepare
        val shared = NSTemporaryDirectory() + NSUUID().UUIDString
        val file = WidgetFile(shared)

        // Do
        val written = listOf(file.write("старое"), file.write("новое"))
        val text = NSString.stringWithContentsOfFile(file.path, NSUTF8StringEncoding, null)
        val excluded = NSURL.fileURLWithPath("$shared/widgets").resourceValuesForKeys(listOf(NSURLIsExcludedFromBackupKey), null)?.get(NSURLIsExcludedFromBackupKey)
        NSFileManager.defaultManager.removeItemAtPath(shared, null)

        // Check
        assertEquals(listOf(true, true), written)
        assertEquals("новое", text)
        assertEquals(true, excluded)
    }
}
