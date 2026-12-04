package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.RecurringMark
import app.moneta.core.analytics.USD
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.cafe
import app.moneta.core.analytics.card
import app.moneta.core.analytics.meta
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringPatternKey
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val twentySixMonths = (0 until 26).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9000L + index)), date = LocalDate(2024, 10, 10).plus(index, DateTimeUnit.MONTH),
        details = OperationDetails.Expense(card, 1_000_000, cafe, null),
    )
}
private val tenWeeks = (0 until 10).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9100L + index)), date = LocalDate(2026, 9, 13).plus(index * 7, DateTimeUnit.DAY),
        details = OperationDetails.Expense(card, 1_000_000, cafe, null),
    )
}
private val everyThirdDay = (0 until 30).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9200L + index)), date = LocalDate(2026, 8, 20).plus(index * 3, DateTimeUnit.DAY),
        details = OperationDetails.Expense(card, 1_000_000L + (index % 3) * 50_000, cafe, null),
    )
}
private fun groceries(comment: String?) = (0 until 9).flatMap { week ->
    val start = LocalDate(2026, 9, 20).plus(week * 6, DateTimeUnit.DAY)
    listOf(0 to 1_000_000L, 2 to 3_000_000L, 4 to 3_000_000L).map { (shift, amount) ->
        operationTemplate.copy(
            id = OperationId(Uuid.fromLongs(0, 9600L + week * 3 + shift / 2)), date = start.plus(shift, DateTimeUnit.DAY),
            details = OperationDetails.Expense(card, amount, cafe, null), comment = comment,
        )
    }
}
private val netflixInDollars = listOf(LocalDate(2026, 8, 10), LocalDate(2026, 9, 10), LocalDate(2026, 10, 10)).mapIndexed { index, date ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9300L + index)), date = date,
        details = OperationDetails.Expense(card, 160_000, cafe, null, Money(399, USD), ConversionSource.BANK_CARD),
    )
}
private val dollarRule = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(0, 9400)),
    OperationDetails.Expense(card, 161_000, cafe, null, Money(399, USD), ConversionSource.BANK_CARD), null,
    RecurrenceRule(LocalDate(2026, 8, 10), null, PeriodUnit.MONTH, 1), null, meta,
)
private val stale = listOf(LocalDate(2026, 5, 10), LocalDate(2026, 6, 10), LocalDate(2026, 7, 10)).mapIndexed { index, date ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9500L + index)), date = date, details = OperationDetails.Expense(card, 1_000_000, cafe, null),
    )
}

private val music = PayeeId(Uuid.fromLongs(0, 9701))
private val cloud = PayeeId(Uuid.fromLongs(0, 9702))
private val grocer = PayeeId(Uuid.fromLongs(0, 9703))
private val bakery = PayeeId(Uuid.fromLongs(0, 9704))

private fun payments(firstId: Long, first: LocalDate, stepDays: Int, count: Int, amount: Long, payee: PayeeId?) = (0 until count).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, firstId + index)), date = first.plus(index * stepDays, DateTimeUnit.DAY),
        details = OperationDetails.Expense(card, amount, cafe, payee),
    )
}
private val twoWeeklyServices = payments(9710, LocalDate(2026, 10, 25), 7, 4, 1_000_000, music) +
    payments(9720, LocalDate(2026, 10, 27), 7, 4, 1_050_000, cloud)
private val twoMonthlyServicesOfOnePrice = payments(9730, LocalDate(2026, 8, 10), 31, 3, 1_000_000, music) +
    payments(9740, LocalDate(2026, 8, 12), 31, 3, 1_050_000, cloud)
private val shopAmongBakeryPurchases = (0 until 9).flatMap { week ->
    val start = LocalDate(2026, 9, 20).plus(week * 6, DateTimeUnit.DAY)
    payments(9750L + week, start, 0, 1, 1_000_000, grocer) +
        payments(9770L + week * 2, start.plus(2, DateTimeUnit.DAY), 2, 2, 3_000_000, bakery)
}

private val butcher = PayeeId(Uuid.fromLongs(0, 9705))
private val shopsWithFloatingAmounts = (0 until 9).flatMap { week ->
    val start = LocalDate(2026, 9, 20).plus(week * 6, DateTimeUnit.DAY)
    val wobble = (week % 3) * 60_000L
    payments(9800L + week, start, 0, 1, 1_000_000 + wobble, grocer) +
        payments(9810L + week, start.plus(2, DateTimeUnit.DAY), 0, 1, 3_000_000 + wobble * 3, bakery) +
        payments(9820L + week, start.plus(4, DateTimeUnit.DAY), 0, 1, 6_000_000 + wobble * 6, butcher)
}
private val monthlyWithoutPayee = payments(9830, LocalDate(2026, 6, 10), 30, 6, 1_000_000, music)
    .mapIndexed { index, operation -> if (index < 4) operation.copy(details = OperationDetails.Expense(card, 1_000_000, cafe, null)) else operation }
private val monthlyOfOnePayee = payments(9840, LocalDate(2026, 8, 10), 31, 3, 1_000_000, music)
private val musicRule = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(0, 9850)), OperationDetails.Expense(card, 1_000_000, cafe, music), null,
    RecurrenceRule(LocalDate(2026, 8, 10), null, PeriodUnit.MONTH, 1), null, meta,
)

private val coffee = PayeeId(Uuid.fromLongs(0, 9706))
private val market = PayeeId(Uuid.fromLongs(0, 9707))
private val marketAmongSteadyShops = (0 until 9).flatMap { week ->
    val start = LocalDate(2026, 9, 20).plus(week * 6, DateTimeUnit.DAY)
    payments(9860L + week, start, 0, 1, 250_000 + (week % 3) * 20_000L, market) +
        payments(9870L + week, start.plus(2, DateTimeUnit.DAY), 0, 1, 25_000, coffee) +
        payments(9880L + week, start.plus(4, DateTimeUnit.DAY), 0, 1, 60_000, bakery)
}
private val weeklyAndMonthlyOfOnePrice = payments(9890, LocalDate(2026, 9, 9), 7, 10, 10_000, music) +
    payments(9900, LocalDate(2026, 9, 12), 31, 3, 10_500, cloud)
private val hiddenSpotifyAndOneApplePayment = payments(9910, LocalDate(2026, 8, 10), 31, 3, 1_000_000, music) +
    payments(9915, LocalDate(2026, 9, 20), 0, 1, 2_500_000, cloud)
private val payeeNamedLaterWithStrayPayment = payments(9920, LocalDate(2026, 5, 10), 30, 4, 1_000_000, null) +
    payments(9925, LocalDate(2026, 9, 7), 30, 2, 1_000_000, music) +
    payments(9930, LocalDate(2026, 9, 20), 0, 1, 2_500_000, cloud)
private val twoServicesAndUnnamedOne = twoMonthlyServicesOfOnePrice + payments(9935, LocalDate(2026, 8, 20), 31, 3, 2_000_000, null)

private fun keyOf(vararg parts: Any) = RecurringPatternKey("${cafe.value}|-|AMD|" + parts.joinToString("|"))

private fun patternsOf(operations: List<Operation>, rules: List<RecurringOperation> = emptyList()) =
    AnalyticsBook.build(baseInput.copy(operations = operations, recurringOperations = rules)).recurring().patterns
        .sortedBy { it.firstDate }

private fun periodsOf(operations: List<Operation>) =
    AnalyticsBook.build(baseInput.copy(operations = operations)).recurring().patterns.map { it.period }

class RecurringDetectorDensityTest {
    @Test
    fun `WHEN monthly payments last twenty six months EXPECT exactly one monthly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.MONTH)

        // Do
        val actual = periodsOf(twentySixMonths)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly payments last ten weeks EXPECT exactly one weekly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.WEEK)

        // Do
        val actual = periodsOf(tenWeeks)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN similar payments come every third day EXPECT no pattern`() {
        // Prepare
        val expected = emptyList<RecurrencePeriod>()

        // Do
        val actual = periodsOf(everyThirdDay)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN small purchases without comment every six days among bigger ones EXPECT no weekly pattern`() {
        // Prepare
        val expected = emptyList<RecurrencePeriod>()

        // Do
        val actual = periodsOf(groceries(comment = null))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same purchases have one comment EXPECT weekly pattern kept`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.WEEK)

        // Do
        val actual = periodsOf(groceries(comment = "Кофе"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments of a dense group EXPECT them not marked as detected`() {
        // Prepare
        val expected = emptyList<RecurringMark>()

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = everyThirdDay)).flows.mapNotNull { it.recurring }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollar subscription from a dram card has a rule with the dollar amount EXPECT pattern regular`() {
        // Prepare
        val expected = Pair(true, dollarRule.id)

        // Do
        val pattern = AnalyticsBook.build(baseInput.copy(operations = netflixInDollars, recurringOperations = listOf(dollarRule)))
            .recurring().patterns.single()
        val actual = Pair(pattern.isRegular, pattern.ruleId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern is stale EXPECT it not listed but its payments marked as detected`() {
        // Prepare
        val expected = Pair(emptyList<RecurrencePeriod>(), List(3) { RecurringMark.DETECTED })

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = stale))
        val actual = Pair(book.recurring().patterns.map { it.period }, book.flows.map { it.recurring })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two weekly services of a similar price without comment differ by payee EXPECT a weekly pattern for each`() {
        // Prepare
        val expected = listOf(Triple(music, RecurrencePeriod.WEEK, 4), Triple(cloud, RecurrencePeriod.WEEK, 4))

        // Do
        val actual = patternsOf(twoWeeklyServices).map { Triple(it.payeeId, it.period, it.occurrences.size) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two monthly services of a similar price differ by payee EXPECT keys with their payees`() {
        // Prepare
        val expected = listOf(music to keyOf("MONTH", music.value), cloud to keyOf("MONTH", cloud.value))

        // Do
        val actual = patternsOf(twoMonthlyServicesOfOnePrice).map { it.payeeId to it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly and monthly services of a similar price differ by payee EXPECT both found whole`() {
        // Prepare
        val expected = listOf(Triple(music, RecurrencePeriod.WEEK, 10), Triple(cloud, RecurrencePeriod.MONTH, 3))

        // Do
        val actual = patternsOf(weeklyAndMonthlyOfOnePrice).map { Triple(it.payeeId, it.period, it.occurrences.size) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN regular purchases of one payee are among frequent purchases of another payee EXPECT no weekly pattern`() {
        // Prepare
        val expected = emptyList<RecurrencePeriod>()

        // Do
        val actual = periodsOf(shopAmongBakeryPurchases)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN three shops are visited weekly with floating amounts EXPECT no weekly pattern`() {
        // Prepare
        val expected = emptyList<RecurrencePeriod>()

        // Do
        val actual = periodsOf(shopsWithFloatingAmounts)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shop with floating amounts is among steady priced payees EXPECT it not found`() {
        // Prepare
        val expected = listOf(coffee, bakery)

        // Do
        val actual = patternsOf(marketAmongSteadyShops).map { it.payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is named only on later payments of a subscription EXPECT one pattern over all payments`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.MONTH to 6)

        // Do
        val actual = patternsOf(monthlyWithoutPayee).map { it.period to it.occurrences.size }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subscription is named later and another payee paid once EXPECT one pattern over all payments`() {
        // Prepare
        val expected = listOf(Triple(RecurrencePeriod.MONTH, 6, keyOf("MONTH")))

        // Do
        val actual = patternsOf(payeeNamedLaterWithStrayPayment).map { Triple(it.period, it.occurrences.size, it.key) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group has one named payee EXPECT the key without payee`() {
        // Prepare
        val expected = listOf(keyOf("MONTH"))

        // Do
        val actual = patternsOf(monthlyOfOnePayee).map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another payee paid once into the group of a subscription EXPECT its key unchanged`() {
        // Prepare
        val expected = listOf(keyOf("MONTH") to false)

        // Do
        val actual = patternsOf(hiddenSpotifyAndOneApplePayment).map { it.key to it.byPayee }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN split group has a subscription without payee EXPECT its key without payee`() {
        // Prepare
        val expected = listOf(
            music to keyOf("MONTH", music.value), cloud to keyOf("MONTH", cloud.value), null to keyOf("MONTH"),
        )

        // Do
        val actual = patternsOf(twoServicesAndUnnamedOne).map { it.payeeId to it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule names one of two services of a similar price EXPECT only that service regular`() {
        // Prepare
        val expected = listOf(music to true, cloud to false)

        // Do
        val actual = patternsOf(twoMonthlyServicesOfOnePrice, listOf(musicRule)).map { it.payeeId to it.isRegular }

        // Check
        assertEquals(expected, actual)
    }
}
