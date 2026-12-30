package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.report.EnvelopePlanFact
import app.moneta.core.analytics.report.PlanFactCell
import app.moneta.core.analytics.report.PriceChange
import app.moneta.core.analytics.report.RecurrencePeriod
import app.moneta.core.analytics.report.RecurringOccurrence
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.designsystem.component.BudgetMatrixCell
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.analytics.state.AnalyticsRefs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val usd = CurrencyCode("USD")
private val today = LocalDate(2026, 11, 18)
private val accountId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val categoryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000002"))
private val prefill = RecurringOperationInput(
    details = OperationDetails.Expense(accountId, 399, categoryId, payeeId = null),
    comment = "Spotify",
    rule = RecurrenceRule(LocalDate(2026, 6, 5), endDate = null, unit = PeriodUnit.MONTH, step = 1),
)
private val monthlyUsd = RecurringPattern(
    key = RecurringPatternKey("cat|spotify|USD|MONTH"),
    categoryId = categoryId,
    comment = "Spotify",
    accountId = accountId,
    payeeId = null,
    period = RecurrencePeriod.MONTH,
    typicalAmount = Money(349, usd),
    lastAmount = Money(399, usd),
    typicalDay = 5,
    annualCost = Money(1_870_000, amd),
    priceChange = null,
    amountVaries = false,
    firstDate = LocalDate(2026, 6, 5),
    lastDate = LocalDate(2026, 11, 5),
    occurrences = emptyList(),
    ruleId = null,
    isRegular = false,
    prefill = prefill,
    isActive = true,
    byPayee = false,
)
private val refsMeta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.fromLongs(0, 9)))
private val appleId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000003"))
private val subscriptionsRefs = AnalyticsRefs(
    categories = listOf(Category(categoryId, null, "Подписки", CategoryKind.EXPENSE, false, false, null, null, null, refsMeta)),
    accounts = emptyList(),
    payees = listOf(Payee(appleId, "Apple", null, refsMeta)),
    tags = emptyList(),
)
private val usdIncrease = PriceChange(Money(349, usd), Money(399, usd), 0.14, LocalDate(2026, 9, 4))
private val amdIncrease = PriceChange(Money(24_000_000, amd), Money(25_000_000, amd), 0.04, LocalDate(2026, 11, 10))
private val pricedUp = monthlyUsd.copy(key = RecurringPatternKey("up"), priceChange = usdIncrease)
private val pricedUpRegular = monthlyUsd.copy(key = RecurringPatternKey("up-regular"), priceChange = usdIncrease, isRegular = true)
private val regular = monthlyUsd.copy(key = RecurringPatternKey("regular"), isRegular = true)
private val varying = regular.copy(key = RecurringPatternKey("varying"), amountVaries = true)
private val month = YearMonth(2026, 11)

class MoneyReportTextsTest {

    @Test
    fun `WHEN reserve is fractional EXPECT genitive singular`() {
        // Prepare
        val expected = "1,6 месяца"

        // Do
        val actual = reserveMonthsText(1.6)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reserve rounds to five whole months EXPECT plural many`() {
        // Prepare
        val expected = "5 месяцев"

        // Do
        val actual = reserveMonthsText(4.98)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reserve is one month EXPECT singular`() {
        // Prepare
        val expected = "1 месяц"

        // Do
        val actual = reserveMonthsText(1.0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both reserve changes known EXPECT signed month and year`() {
        // Prepare
        val expected = "+0,1 за месяц · −0,7 за год"

        // Do
        val actual = reserveChangeText(0.1, -0.7)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no reserve change known EXPECT null`() {
        // Do
        val actual = reserveChangeText(null, null)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN three amounts lack a rate EXPECT few form`() {
        // Prepare
        val expected = "3 суммы не учтены — нет курса"

        // Do
        val actual = missingRateText(3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN five amounts lack a rate EXPECT many form`() {
        // Prepare
        val expected = "5 сумм не учтено — нет курса"

        // Do
        val actual = missingRateText(5)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stable envelopes overspent equally EXPECT one count`() {
        // Prepare
        val expected = "Перерасход 3 месяца из 4"

        // Do
        val actual = overspendingTitle(listOf(3, 3), 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stable envelopes overspent differently EXPECT range`() {
        // Prepare
        val expected = "Перерасход 3–4 месяца из 4"

        // Do
        val actual = overspendingTitle(listOf(4, 3), 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN patterns grouped EXPECT price increase first and each pattern once`() {
        // Prepare
        val expected = listOf(
            RecurringGroup.PriceUp to listOf(pricedUp, pricedUpRegular),
            RecurringGroup.NotRegular to listOf(monthlyUsd),
            RecurringGroup.Regular to listOf(regular),
        )

        // Do
        val actual = groupRecurring(listOf(pricedUp, monthlyUsd, regular, pricedUpRegular))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN price rose in a foreign currency EXPECT old and new price`() {
        // Prepare
        val expected = "3,49 → 3,99\u00A0$"

        // Do
        val actual = recurringNoteText(pricedUp, amd, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN price rose in the main currency EXPECT difference since the month`() {
        // Prepare
        val expected = "+10\u2006\u2060000 с ноября"

        // Do
        val actual = recurringNoteText(monthlyUsd.copy(priceChange = amdIncrease), amd, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN regular pattern amount varies EXPECT amount varies note`() {
        // Prepare
        val expected = "сумма меняется"

        // Do
        val actual = recurringNoteText(varying, amd, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern is not regular EXPECT since first month`() {
        // Prepare
        val expected = "с июня"

        // Do
        val actual = recurringNoteText(monthlyUsd, amd, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN steady regular pattern EXPECT no note`() {
        // Do
        val actual = recurringNoteText(regular, amd, today)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN price rose EXPECT row amount is the new price`() {
        // Prepare
        val expected = "каждый месяц · 3,99\u00A0$"

        // Do
        val actual = recurrenceAmountText(pricedUp)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly pattern detail EXPECT weekday in dative plural`() {
        // Prepare
        val expected = "каждую неделю, по средам"

        // Do
        val actual = recurrenceDetailText(monthlyUsd.copy(period = RecurrencePeriod.WEEK, typicalDay = 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern has no comment EXPECT how text without comment`() {
        // Prepare
        val expected = "Узнали по категории, сумме ±15\u00A0% и промежутку в год ±3\u00A0дня. Операций сама аналитика не создаёт."

        // Do
        val actual = recurringHowText(RecurrencePeriod.YEAR, hasComment = false, hasPayee = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern has a payee and a comment EXPECT how text with both`() {
        // Prepare
        val expected = "Узнали по категории, получателю, сумме ±15\u00A0%, промежутку в месяц ±3\u00A0дня и комментарию. " +
            "Операций сама аналитика не создаёт."

        // Do
        val actual = recurringHowText(RecurrencePeriod.MONTH, hasComment = true, hasPayee = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern has a payee and no comment EXPECT payee in the title`() {
        // Prepare
        val pattern = monthlyUsd.copy(comment = null, payeeId = appleId)
        val expected = "Подписки / Apple"

        // Do
        val actual = patternTitle(pattern, subscriptionsRefs)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comment repeats the category name EXPECT payee in the title`() {
        // Prepare
        val pattern = monthlyUsd.copy(comment = "подписки", payeeId = appleId)
        val expected = "Подписки / Apple"

        // Do
        val actual = patternTitle(pattern, subscriptionsRefs)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern has a comment and a payee EXPECT comment in the title`() {
        // Prepare
        val pattern = monthlyUsd.copy(payeeId = appleId)
        val expected = "Подписки / Spotify"

        // Do
        val actual = patternTitle(pattern, subscriptionsRefs)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history is two months EXPECT the length in the explanation`() {
        // Prepare
        val expected = "Платёж считается повторяющимся после трёх похожих раз: та же категория, близкая сумма и ровный " +
            "промежуток. Истории пока 2 месяца."

        // Do
        val actual = noRecurringText(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more was taken from savings than put EXPECT honest label and positive amount`() {
        // Prepare
        val expected = "забрали из накоплений больше, чем отложили" to "50\u2006\u2060000\u00A0֏"

        // Do
        val actual = savingsTransfersLine(Money(-5_000_000, amd))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no transfers to savings EXPECT no line`() {
        // Do
        val actual = savingsTransfersLine(Money(0, amd))

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN spending is above the allocation EXPECT over cell`() {
        // Prepare
        val expected = BudgetMatrixCell("112\u00A0%", 1.12f, over = true, partial = false)

        // Do
        val actual = matrixCell(PlanFactCell(month, Money(3_000_000, amd), Money(3_360_000, amd), 1.12, isPartial = false))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspending rounds to 100 percent EXPECT not red`() {
        // Prepare
        val expected = BudgetMatrixCell("100\u00A0%", 1.004f, over = false, partial = true)

        // Do
        val actual = matrixCell(PlanFactCell(month, Money(100_000, amd), Money(100_400, amd), 1.004, isPartial = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN current month spent exactly the allocation EXPECT paid cell`() {
        // Prepare
        val expected = BudgetMatrixCell("100\u00A0%", 1f, over = false, partial = true, paid = true)

        // Do
        val actual = matrixCell(PlanFactCell(month, Money(25_000_000, amd), Money(25_000_000, amd), 1.0, isPartial = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing allocated EXPECT empty cell`() {
        // Do
        val actual = matrixCell(PlanFactCell(month, Money(0, amd), Money(500_000, amd), null, isPartial = false))

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN stable overspending note EXPECT allocation and average`() {
        // Prepare
        val expected = "Распределено 30\u2006\u2060000, тратится в среднем ≈\u00A033\u2006\u2060300\u00A0֏"
        val envelope = EnvelopePlanFact(categoryId, emptyList(), 3, true, Money(3_330_000, amd), Money(3_000_000, amd))

        // Do
        val actual = overspendingNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN line spans a few percent EXPECT range on whole steps`() {
        // Prepare
        val expected = 35L..40L

        // Do
        val actual = roundChartRange(36, 39, listOf(5L, 10L, 20L))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shifting months across a year EXPECT the next year`() {
        // Prepare
        val expected = YearMonth(2027, 3)

        // Do
        val actual = YearMonth(2026, 11).shiftedBy(4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN making a pattern regular EXPECT form from the latest payment with the pattern period`() {
        // Prepare
        val latest = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
        val pattern = monthlyUsd.copy(
            period = RecurrencePeriod.WEEK,
            prefill = prefill.copy(rule = prefill.rule.copy(unit = PeriodUnit.WEEK)),
            occurrences = listOf(
                RecurringOccurrence(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000011")), LocalDate(2026, 11, 4), Money(399, usd)),
                RecurringOccurrence(latest, LocalDate(2026, 11, 18), Money(399, usd)),
                RecurringOccurrence(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000013")), LocalDate(2026, 11, 11), Money(399, usd)),
            ),
        )
        val expected = RecurringFormRoute(fromOperationId = latest.value.toString(), unit = "WEEK", step = 1)

        // Do
        val actual = makeRegularRoute(pattern)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN age in days EXPECT the noun agrees with the number`() {
        // Prepare
        val expected = listOf("1 день", "2 дня", "5 дней", "21 день")

        // Do
        val actual = listOf(1, 2, 5, 21).map(::ageDaysText)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN age grew EXPECT plus days a month`() {
        // Prepare
        val expected = "+5 дн. за месяц"

        // Do
        val actual = ageChangeText(5)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN age fell EXPECT minus days a month`() {
        // Prepare
        val expected = "−3 дн. за месяц"

        // Do
        val actual = ageChangeText(-3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN age unchanged EXPECT no change a month`() {
        // Prepare
        val expected = "без изменений за месяц"

        // Do
        val actual = ageChangeText(0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no age yet EXPECT no value in the line`() {
        // Do
        val actual = ageLineValue(null)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN age known EXPECT short days in the line`() {
        // Prepare
        val expected = "34 дн."

        // Do
        val actual = ageLineValue(34)

        // Check
        assertEquals(expected, actual)
    }
}
