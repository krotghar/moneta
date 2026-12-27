package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))

private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000051"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000052"))
private val utilities = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000053"))
private val categories = listOf(
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(utilities, home, "Utilities", CategoryKind.EXPENSE, true, false, null, null, null, meta),
).associateBy { it.id }

private fun line(amount: Long) = BreakdownLine.OperationLine(
    OperationId(Uuid.NIL), LocalDate(2026, 10, 5), OperationKind.EXPENSE, AccountId(Uuid.NIL), null,
    Money(amount, AMD), null, Money(amount, AMD),
)

private val empty = Figure(Money(0, AMD), emptyList())
private val rentSpending = Figure.of(AMD, listOf(line(-150)))
private val utilitiesSpendingWithRefund = Figure.of(AMD, listOf(line(-350), line(200)))

private val activeOctober = BudgetMonth.Active(
    month = october,
    mainCurrency = AMD,
    startMonth = october,
    free = empty,
    envelopes = listOf(
        Envelope(rent, empty, empty, rentSpending, rentSpending, empty),
        Envelope(utilities, empty, empty, utilitiesSpendingWithRefund, utilitiesSpendingWithRefund, empty),
    ),
    warnings = emptyList(),
)

private val nothing = PastFigures(Money(0, AMD), Money(0, AMD), Money(0, AMD), null)
private val emptyMonth = PastMonth(september, false, emptyMap(), emptyMap(), nothing)
private val septemberSpent = PastMonth(september, true, mapOf(rent to nothing.copy(spent = Money(10_000, AMD))), emptyMap(), nothing)
private val octoberSpent = PastMonth(october, true, mapOf(rent to nothing.copy(spent = Money(20_000, AMD))), emptyMap(), nothing)
private val novemberSpent = PastMonth(november, true, mapOf(rent to nothing.copy(spent = Money(30_001, AMD))), emptyMap(), nothing)

class PastMonthsTest {

    @Test
    fun `WHEN three months had spending EXPECT their average rounded to whole units`() {
        // Prepare
        val past = listOf(septemberSpent, octoberSpent, novemberSpent)
        val expected = Money(20_000, AMD)

        // Do
        val actual = usualSpent(past, december, AMD) { it.envelopes[rent]?.spent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN average is a half unit EXPECT it rounded away from zero`() {
        // Prepare
        val past = listOf(septemberSpent, octoberSpent)
        val expected = listOf(Money(200, AMD), Money(-200, AMD))

        // Do
        val actual = listOf(100L, -100L).map { base ->
            usualSpent(past, december, AMD) { Money(if (it.month == september) base else base * 2, AMD) }
        }

        // Check
        assertEquals<List<Money?>>(expected, actual)
    }

    @Test
    fun `WHEN a month is not over yet EXPECT it left out`() {
        // Prepare
        val past = listOf(septemberSpent, octoberSpent, novemberSpent)
        val expected = Money(15_000, AMD)

        // Do
        val actual = usualSpent(past, november, AMD) { it.envelopes[rent]?.spent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month had no spending at all EXPECT it not counted`() {
        // Prepare
        val past = listOf(emptyMonth, octoberSpent)
        val expected = Money(20_000, AMD)

        // Do
        val actual = usualSpent(past, december, AMD) { it.envelopes[rent]?.spent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the envelope was not spent in a counted month EXPECT that month counted as zero`() {
        // Prepare
        val past = listOf(septemberSpent.copy(envelopes = emptyMap()), octoberSpent)
        val expected = Money(10_000, AMD)

        // Do
        val actual = usualSpent(past, december, AMD) { it.envelopes[rent]?.spent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no month to count EXPECT null`() {
        // Prepare
        val past = listOf(emptyMonth, novemberSpent)
        val expected: Money? = null

        // Do
        val actual = usualSpent(past, november, AMD) { it.envelopes[rent]?.spent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has refunds and an archived subcategory EXPECT net and gross spending by envelope, group and total`() {
        // Prepare
        val rentFigures = PastFigures(Money(0, AMD), Money(150, AMD), Money(150, AMD), Money(-150, AMD))
        val utilitiesFigures = PastFigures(Money(0, AMD), Money(150, AMD), Money(350, AMD), Money(-150, AMD))
        val whole = PastFigures(Money(0, AMD), Money(300, AMD), Money(500, AMD), Money(-300, AMD))
        val expected = PastMonth(
            october, true, mapOf(rent to rentFigures, utilities to utilitiesFigures), mapOf(home to whole), whole,
        )

        // Do
        val actual = pastMonth(activeOctober, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group averaged EXPECT the average of its sum, not the sum of rounded averages`() {
        // Prepare
        val past = listOf(pastMonth(activeOctober, categories))
        val expected = Money(300, AMD)

        // Do
        val actual = usualSpent(past, december, AMD) { it.groups[home]?.spent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the budget start EXPECT its spending counted and no available`() {
        // Prepare
        val month = BudgetMonth.BeforeStart(
            september, AMD, october, listOf(ReferenceEnvelope(rent, empty, rentSpending)), emptyList(),
        )
        val expected = Money(200, AMD) to null

        // Do
        val past = pastMonth(month, categories)
        val actual = usualSpent(listOf(past), december, AMD) { it.envelopes[rent]?.spent } to past.total.available

        // Check
        assertEquals<Pair<Money?, Money?>>(expected, actual)
    }
}
