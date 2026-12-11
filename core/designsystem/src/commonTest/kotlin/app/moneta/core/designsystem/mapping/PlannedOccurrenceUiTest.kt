package app.moneta.core.designsystem.mapping

import app.moneta.core.designsystem.component.AmountKind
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
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 1)
private val december10 = LocalDate(2026, 12, 10)
private val november28 = LocalDate(2026, 11, 28)

private val meta = RecordMeta(
    Instant.fromEpochSeconds(0),
    Instant.fromEpochSeconds(0),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000ff")),
)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a2"))
private val card = Account(cardId, "Карта Ameria", AccountType.CARD, amd, true, false, Money(0, amd), LocalDate(2026, 1, 1), null, null, meta)
private val deposit = card.copy(id = depositId, name = "Вклад", type = AccountType.DEPOSIT, inBudget = false)
private val offBudgetCard = card.copy(inBudget = false)

private val housingId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1"))
private val rentId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c2"))
private val housing = Category(housingId, null, "Жильё", CategoryKind.EXPENSE, false, false, 0, "home", null, meta)
private val rent = Category(rentId, housingId, "Аренда", CategoryKind.EXPENSE, false, false, 1, "home", null, meta)
private val landlordId = PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b1"))
private val landlord = Payee(landlordId, "Арендодатель", null, meta)

private val lookup = PlannedLookup.of(listOf(card, deposit), listOf(housing, rent), listOf(landlord))
private val offBudgetLookup = PlannedLookup.of(listOf(offBudgetCard), listOf(housing, rent), listOf(landlord))

private val rentRule = RecurringOperation(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-0000000000e1")),
    details = OperationDetails.Expense(cardId, 250_000, rentId, landlordId),
    comment = null,
    rule = RecurrenceRule(LocalDate(2026, 10, 10), null, PeriodUnit.MONTH, 1),
    externalRef = null,
    meta = meta,
)
private val transferRule = rentRule.copy(details = OperationDetails.Transfer(cardId, 50_000, depositId, 50_000, null))
private val debtRule = rentRule.copy(details = OperationDetails.Debt(cardId, 250_000, DebtDirection.GIVEN, landlordId))
private val incomeRule = rentRule.copy(details = OperationDetails.Income(cardId, 650_000, null, landlordId))
private val oneTimeRule = rentRule.copy(rule = RecurrenceRule(december10, null, PeriodUnit.DAY, 1, count = 1))
private val uncategorizedRule = rentRule.copy(details = OperationDetails.Expense(cardId, 250_000, null, null))

class PlannedOccurrenceUiTest {

    @Test
    fun `WHEN occurrence is in the future EXPECT frequency badge and no actions`() {
        // Prepare
        val expected = "ежемесячно" to false

        // Do
        val row = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, december10), today, lookup)!!
        val actual = row.badge to row.actionable

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is overdue EXPECT badge since the date and actions`() {
        // Prepare
        val expected = "ждёт с 28 ноя" to true

        // Do
        val row = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, november28), today, lookup)!!
        val actual = row.badge to row.actionable

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is due today EXPECT badge today and actions`() {
        // Prepare
        val expected = "сегодня" to true

        // Do
        val row = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, today), today, lookup)!!
        val actual = row.badge to row.actionable

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is overdue EXPECT row marked late`() {
        // Prepare
        val expected = true

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, november28), today, lookup)!!.overdue

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is due today EXPECT row not marked late`() {
        // Prepare
        val expected = false

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, today), today, lookup)!!.overdue

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is an expense with category and payee EXPECT category path as title and payee with account as subtitle`() {
        // Prepare
        val expected = "Жильё / Аренда" to "Арендодатель · Карта Ameria"

        // Do
        val row = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, december10), today, lookup)!!
        val actual = row.title to row.subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN future occurrence is drawn in the account card EXPECT its date as the badge`() {
        // Prepare
        val expected = "10 дек"

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, december10), today, lookup, forAccount = cardId)!!.badge

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overdue occurrence is drawn in the account card EXPECT badge since the date`() {
        // Prepare
        val expected = "ждёт с 28 ноя"

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, november28), today, lookup, forAccount = cardId)!!.badge

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense row is drawn in the card of its account EXPECT subtitle without that account`() {
        // Prepare
        val expected = "Арендодатель"

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, december10), today, lookup, forAccount = cardId)!!.subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income row is drawn in the card of its account EXPECT subtitle without that account`() {
        // Prepare
        val expected = "Арендодатель"

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(incomeRule, december10), today, lookup, forAccount = cardId)!!.subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt row is drawn in the card of its account EXPECT subtitle without that account`() {
        // Prepare
        val expected = ""

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(debtRule, december10), today, lookup, forAccount = cardId)!!.subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is a transfer EXPECT both account names as the title`() {
        // Prepare
        val expected = "Карта Ameria → Вклад"

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(transferRule, december10), today, lookup)!!.title

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account of the rule is unknown EXPECT no row`() {
        // Prepare
        val empty = PlannedLookup.of(emptyList(), emptyList(), emptyList())

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, december10), today, empty)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN expense with category is on a budget account EXPECT hint names the envelope`() {
        // Prepare
        val expected = "Пока не проведена, баланс счёта и бюджет не меняются. У конверта «Аренда» она видна справочно: «ожидается 2\u2009\u2060500\u00A0֏»."

        // Do
        val actual = PlannedOccurrenceUi.sheet(PlannedOccurrence(rentRule, december10), lookup)!!.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is off budget EXPECT hint without the envelope`() {
        // Prepare
        val expected = "Пока не проведена, баланс счёта и бюджет не меняются."

        // Do
        val actual = PlannedOccurrenceUi.sheet(PlannedOccurrence(rentRule, december10), offBudgetLookup)!!.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense has no category EXPECT hint without the envelope`() {
        // Prepare
        val expected = "Пока не проведена, баланс счёта и бюджет не меняются."

        // Do
        val actual = PlannedOccurrenceUi.sheet(PlannedOccurrence(uncategorizedRule, december10), lookup)!!.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sheet of a monthly rent is built EXPECT lines and rule link of the canvas`() {
        // Prepare
        val expected = listOf(
            PlannedSheetLine("event", "Дата", "по правилу", "10 декабря, чт"),
            PlannedSheetLine("credit_card", "Счёт", null, "Карта Ameria"),
            PlannedSheetLine("storefront", "Получатель", null, "Арендодатель"),
        ) to "каждый месяц, 10-го · без окончания"

        // Do
        val sheet = PlannedOccurrenceUi.sheet(PlannedOccurrence(rentRule, december10), lookup)!!
        val actual = sheet.lines to sheet.ruleText

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer row is built for its target account EXPECT the credited side`() {
        // Prepare
        val crossCurrency = transferRule.copy(details = OperationDetails.Transfer(cardId, 50_000, depositId, 40_000, null))
        val expected = Money(40_000, amd) to AmountKind.Transfer

        // Do
        val row = PlannedOccurrenceUi.row(PlannedOccurrence(crossCurrency, december10), today, lookup, forAccount = depositId)!!
        val actual = row.amount to row.amountKind

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row is built EXPECT its key is the rule and the planned date`() {
        // Prepare
        val expected = OccurrenceKey(rentRule.id, december10)

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(rentRule, december10), today, lookup)!!.key

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is a debt EXPECT sheet hint without the manual posting remark`() {
        // Prepare
        val expected = "Пока не проведена, баланс счёта и бюджет не меняются."

        // Do
        val actual = PlannedOccurrenceUi.sheet(PlannedOccurrence(debtRule, november28), lookup)!!.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule waits in the future EXPECT its date as badge`() {
        // Prepare
        val expected = "10 дек"

        // Do
        val actual = PlannedOccurrenceUi.row(PlannedOccurrence(oneTimeRule, december10), today, lookup)!!.badge

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sheet of a one-time rule is built EXPECT no rule caption and no rule link`() {
        // Prepare
        val expected = listOf(
            PlannedSheetLine("event", "Дата", null, "10 декабря, чт"),
            PlannedSheetLine("credit_card", "Счёт", null, "Карта Ameria"),
            PlannedSheetLine("storefront", "Получатель", null, "Арендодатель"),
        ) to null

        // Do
        val sheet = PlannedOccurrenceUi.sheet(PlannedOccurrence(oneTimeRule, december10), lookup)!!
        val actual = sheet.lines to sheet.ruleText

        // Check
        assertEquals(expected, actual)
    }
}
