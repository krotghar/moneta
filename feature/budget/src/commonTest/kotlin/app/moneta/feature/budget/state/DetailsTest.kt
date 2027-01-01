package app.moneta.feature.budget.state

import app.moneta.feature.budget.ui.FROM_SAVINGS_TITLE
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.RateTable
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))

private fun uuid(number: Int) = Uuid.parse("00000000-0000-0000-0000-${number.toString().padStart(12, '0')}")

private val home = CategoryId(uuid(31))
private val rent = CategoryId(uuid(32))
private val utilities = CategoryId(uuid(33))
private val old = CategoryId(uuid(34))
private val card = AccountId(uuid(11))
private val savings = AccountId(uuid(12))
private val aram = PayeeId(uuid(21))
private val categories = listOf(
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(utilities, home, "Utilities", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(old, null, "Trips", CategoryKind.EXPENSE, true, false, null, null, null, meta),
)
private val accounts = listOf(
    Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), LocalDate(2026, 1, 1), null, null, meta),
    Account(savings, "Savings", AccountType.CARD, AMD, false, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta),
)

private fun operation(number: Int, day: Int, details: OperationDetails, comment: String? = null) =
    Operation(OperationId(uuid(100 + number)), LocalDate(2026, 12, day), details, comment, emptySet(), null, null, null, meta)

private fun allocation(number: Int, category: CategoryId, month: YearMonth, amount: Long) =
    BudgetAllocation(BudgetAllocationId(uuid(200 + number)), category, month, Money(amount, AMD), null, meta)

private val rentExpense = operation(1, 3, OperationDetails.Expense(card, 9_000, rent, aram), "flat")
private val utilitiesExpense = operation(2, 4, OperationDetails.Expense(card, 5_000, utilities, null))
private val utilitiesRefund = operation(3, 5, OperationDetails.Income(card, 1_000, utilities, null))
private val homeExpense = operation(4, 6, OperationDetails.Expense(card, 700, home, null))
private val transfer = operation(5, 7, OperationDetails.Transfer(card, 100, savings, 100, rent))
private val debt = operation(6, 8, OperationDetails.Debt(card, 200, DebtDirection.GIVEN, aram, rent))
private val operations = listOf(rentExpense, utilitiesExpense, utilitiesRefund, homeExpense, transfer, debt)

private val allocations = listOf(
    allocation(1, home, november, 4_000),
    allocation(2, home, december, 2_000),
    allocation(3, rent, december, 8_000),
    allocation(4, utilities, december, 3_000),
    allocation(5, old, december, 500),
)

private fun state(
    allocations: List<BudgetAllocation>,
    operations: List<Operation>,
    startMonth: YearMonth = november,
) = BudgetUiMapper.budget(
    BudgetSnapshot.Ready(
        BudgetCalculator.calculate(
            BudgetInput(
                mainCurrency = AMD,
                startMonth = startMonth,
                accounts = accounts,
                categories = categories,
                operations = operations,
                allocations = allocations,
                rates = RateTable(emptyList(), AMD),
                today = LocalDate(2026, 12, 10),
            ),
            december,
        ).month(december),
    ),
    categories,
    accounts,
    operations,
    listOf(Payee(aram, "Aram", null, meta)),
) as BudgetUiState.Ready

private val funded = state(allocations, operations)

/** «Home» has no money of its own: both subcategories stay in the red. */
private val unfunded = state(allocations.filter { it.categoryId != home }, operations - homeExpense)

/** «Home» has spent with nothing of its own. */
private val directMinus = state(allocations.filter { it.categoryId != home }, listOf(homeExpense))

private val beforeStart = state(allocations, operations, startMonth = january)

private fun BudgetUiState.Ready.envelope(id: CategoryId) = envelopes.first { it.categoryId == id }

private fun BudgetUiState.Ready.group() = groupMembers(this, groups.first { it.categoryId == home })

private fun DetailsSum.added() = lines.map { it.amount }.sum(AMD)

private fun BudgetUiState.Ready.actions(id: CategoryId, current: YearMonth = december, overForm: Boolean = false) =
    detailActions(this, id, current, overForm).map { it.kind to it.amount?.amountMinor }

class DetailsTest {

    @Test
    fun `WHEN envelopes are listed by lines EXPECT each to add up to its available`() {
        // Prepare
        val expected = funded.envelopes.map { it.available?.total }

        // Do
        val actual = funded.envelopes.map { envelopeLines(it, funded).added() }

        // Check
        assertEquals<List<Money?>>(expected, actual)
    }

    @Test
    fun `WHEN groups are listed by lines EXPECT each to add up to the group`() {
        // Prepare
        val states = listOf(funded, unfunded, directMinus)
        val expected = states.map { state -> state.groups.first { it.categoryId == home }.available }

        // Do
        val actual = states.map { groupLines(it.group(), it).added() }

        // Check
        assertEquals<List<Money?>>(expected, actual)
    }

    @Test
    fun `WHEN budget is not started EXPECT what is left of the plan with no carryover`() {
        // Prepare
        val expected = listOf(
            "Распределено на группу" to 2_000L, "Распределено в подкатегории" to 11_000L, "Потрачено" to -15_000L,
            "Возвраты" to 1_000L, "Осталось по плану" to -1_000L,
        )

        // Do
        val sum = groupLines(beforeStart.group(), beforeStart)
        val actual = (sum.lines + sum.total).map { it.title to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group has nothing allocated of its own EXPECT no line of it`() {
        // Prepare
        val expected = false

        // Do
        val actual = groupLines(unfunded.group(), unfunded).lines.any { it.title == "Распределено на группу" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has money EXPECT the edit the main button`() {
        // Prepare
        val expected = listOf(DetailActionKind.Edit to null, DetailActionKind.Take to null, DetailActionKind.Give to null)

        // Do
        val actual = funded.actions(home)

        // Check
        assertEquals<List<Pair<DetailActionKind, Long?>>>(expected, actual)
    }

    @Test
    fun `WHEN the group has no money of its own EXPECT its amount to be set all the same`() {
        // Prepare
        val state = state(emptyList(), emptyList())
        val expected = listOf(DetailActionKind.Edit, DetailActionKind.Take, DetailActionKind.Give)

        // Do
        val actual = state.actions(home).map { it.first }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group cannot cover its subcategories EXPECT covering the sum of their minuses`() {
        // Prepare
        val expected = listOf(DetailActionKind.CoverFromFree to 2_300L, DetailActionKind.Take to null, DetailActionKind.Edit to null)

        // Do
        val actual = unfunded.actions(home)

        // Check
        assertEquals<List<Pair<DetailActionKind, Long?>>>(expected, actual)
    }

    @Test
    fun `WHEN the group itself is in the red EXPECT it covered and taken for`() {
        // Prepare
        val expected = listOf(DetailActionKind.CoverFromFree to 700L, DetailActionKind.Take to null, DetailActionKind.Edit to null)

        // Do
        val actual = directMinus.actions(home)

        // Check
        assertEquals<List<Pair<DetailActionKind, Long?>>>(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has money EXPECT it returned from the current month on only`() {
        // Prepare
        val expected = listOf(listOf(DetailActionKind.ReturnRest), emptyList())

        // Do
        val actual = listOf(december, january).map { current -> funded.actions(old, current).map { it.first } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope is in the red EXPECT only covering it`() {
        // Prepare
        val state = state(emptyList(), listOf(operation(7, 9, OperationDetails.Expense(card, 300, old, null))))
        val expected = listOf(DetailActionKind.CoverFromFree, DetailActionKind.Take)

        // Do
        val actual = state.actions(old).map { it.first }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card of a group lies over the allocation EXPECT only the change of its amount`() {
        // Prepare
        val expected = listOf(DetailActionKind.Edit) to emptyList<DetailActionKind>()

        // Do
        val actual = detailActions(funded, home, december, overForm = true, editsGroup = true).map { it.kind } to
            detailActions(funded, rent, december, overForm = true, editsGroup = true).map { it.kind }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not started or the card lies over a form EXPECT no buttons`() {
        // Prepare
        val expected = listOf(emptyList<Pair<DetailActionKind, Long?>>(), emptyList())

        // Do
        val actual = listOf(beforeStart.actions(home), funded.actions(home, overForm = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group card is made EXPECT its warning and note for what is not covered`() {
        // Prepare
        val expected = "Если не покрыть до конца декабря, 23\u00A0֏ спишутся из Свободных января." to
            "перерасход подкатегорий · 23\u00A0֏"

        // Do
        val details = detailsOf(unfunded, home, december)!!
        val actual = details.warning to details.note?.text

        // Check
        assertEquals<Pair<String?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN free money is listed by lines EXPECT them to add up to it`() {
        // Prepare
        val expected = funded.free!!.total

        // Do
        val actual = freeDetails(funded)!!.sum.added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations of a group are listed EXPECT each named by what it is without the account`() {
        // Prepare
        val expected = listOf(
            "Долг · Aram" to "8 дек",
            "Card → Savings" to "7 дек",
            "Home" to "6 дек",
            "Utilities" to "5 дек",
            "Utilities" to "4 дек",
            "Rent" to "3 дек · Aram · flat",
        )

        // Do
        val actual = detailsOf(funded, home, december)!!.operations.map { it.row.title to it.row.subtitle }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an awaited payment is for today EXPECT it said so and not late`() {
        // Prepare
        val line = BreakdownLine.ExpectedRecurringLine(
            RecurringOperationId(uuid(90)), LocalDate(2026, 12, 10), Money(100, AMD), null, Money(-100, AMD),
        )
        val expected = "сегодня" to false

        // Do
        val row = plannedRowUi(line, funded.envelope(rent), funded.copy(today = LocalDate(2026, 12, 10)))
        val actual = row.badge to row.late

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a purchase was in another currency EXPECT its own sum and what left the account`() {
        // Prepare
        val id = rentExpense.id
        val bought = funded.copy(
            names = funded.names.copy(
                operations = funded.names.operations + (id to funded.names.operations.getValue(id).copy(purchase = Money(2_000, USD))),
            ),
        )
        val line = detailsOf(funded, home, december)!!.operations.first { it.operationId == id }
        val expected = Money(2_000, USD) to "\u2192\u00A0${formatAmount(line.row.amount, AmountSign.Auto)}"

        // Do
        val row = detailsOf(bought, home, december)!!.operations.first { it.operationId == id }.row
        val actual = row.amount to row.second

        // Check
        assertEquals<Pair<Money, String?>>(expected, actual)
    }

    @Test
    fun `WHEN money came from savings EXPECT it a section of the free money`() {
        // Prepare
        val saved = operation(7, 9, OperationDetails.Transfer(savings, 300, card, 300, null))
        val state = state(allocations, operations + saved)
        val expected = listOf(FROM_SAVINGS_TITLE to Money(300, AMD))

        // Do
        val actual = freeDetails(state)!!.sections.filter { it.title == FROM_SAVINGS_TITLE }.map { it.title to it.total }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month before left money and the next one is planned EXPECT both as lines of the free money`() {
        // Prepare
        val state = state(allocations + allocation(8, rent, january, 1_000), operations)
        val expected = listOf("Осталось с ноября", "Отложено на январь 2027")

        // Do
        val actual = freeDetails(state)!!.sum.lines.map { it.title }.filter { it in expected }

        // Check
        assertEquals(expected, actual)
    }
}
