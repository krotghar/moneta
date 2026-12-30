package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsInput
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.PayeesReport
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.payees
import app.moneta.core.budget.RateTable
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
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.analytics.state.AnalyticsRefs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.fromLongs(0, 1)),
)
private val card = AccountId(Uuid.fromLongs(0, 11))
private val food = CategoryId(Uuid.fromLongs(0, 31))
private val shop = PayeeId(Uuid.fromLongs(0, 51))
private val market = PayeeId(Uuid.fromLongs(0, 52))
private val removed = PayeeId(Uuid.fromLongs(0, 53))

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))

private val atShopFirst = OperationId(Uuid.fromLongs(0, 201))
private val atShopSecond = OperationId(Uuid.fromLongs(0, 202))
private val atMarket = OperationId(Uuid.fromLongs(0, 203))
private val withoutPayee = OperationId(Uuid.fromLongs(0, 204))
private val refundFromShop = OperationId(Uuid.fromLongs(0, 205))

private val expense = Operation(
    atShopFirst, LocalDate(2026, 11, 2), OperationDetails.Expense(card, 3_000, food, shop),
    null, emptySet(), null, null, null, meta,
)

private fun bookOf(vararg operations: Operation) = AnalyticsBook.build(
    AnalyticsInput(
        mainCurrency = AMD,
        budgetStartMonth = YearMonth(2026, 9),
        accounts = listOf(Account(card, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)),
        categories = listOf(
            Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
            Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
        ),
        operations = operations.toList(),
        allocations = emptyList(),
        recurringOperations = emptyList(),
        hiddenPatterns = emptySet(),
        rates = RateTable(emptyList(), AMD),
        today = LocalDate(2026, 11, 18),
    ),
)

private val book = bookOf(
    expense,
    expense.copy(id = atShopSecond, date = LocalDate(2026, 11, 3), details = OperationDetails.Expense(card, 6_000, food, shop)),
    expense.copy(id = atMarket, date = LocalDate(2026, 11, 4), details = OperationDetails.Expense(card, 1_000, food, market)),
    expense.copy(id = withoutPayee, date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(card, 2_000, food, null)),
)
private val bookWithOnlyRefund = bookOf(
    expense.copy(id = refundFromShop, details = OperationDetails.Income(card, 500, food, shop)),
)

private val refundExceedsExpense = bookOf(
    expense.copy(id = atShopFirst, details = OperationDetails.Expense(card, 1_000, food, shop)),
    expense.copy(id = refundFromShop, details = OperationDetails.Income(card, 5_000, food, shop)),
)

private val refs = AnalyticsRefs(
    categories = emptyList(),
    accounts = emptyList(),
    payees = listOf(Payee(shop, "Shop", null, meta)),
    tags = emptyList(),
)

private val pickedShop = PayeesParams(pick = PayeePick(shop), pickedIn = november)

class PayeesScreenTest {

    @Test
    fun `WHEN payee picked and period changed EXPECT pick dropped`() {
        // Prepare
        val expected = PayeesParams()

        // Do
        val actual = pickedShop.forPeriod(october)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN picked payee tapped again EXPECT pick removed`() {
        // Prepare
        val expected = PayeesParams()

        // Do
        val actual = pickedShop.toggle(shop, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind changed EXPECT pick dropped`() {
        // Prepare
        val expected = PayeesParams(kind = TopKind.INCOMES)

        // Do
        val actual = pickedShop.withKind(TopKind.INCOMES)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row without payee picked EXPECT operations without payee`() {
        // Prepare
        val params = PayeesParams(pick = PayeePick(null), pickedIn = november)
        val expected = listOf(withoutPayee)

        // Do
        val actual = payeesData(book, november, params).ops?.flows?.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing picked EXPECT no operations computed`() {
        // Prepare
        val expected = null

        // Do
        val actual = payeesData(book, november, PayeesParams()).ops

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row has operations EXPECT count and average ticket in subtitle`() {
        // Prepare
        val row = book.payees(november).rows.single { it.payeeId == shop }
        val expected = "2 операции · в среднем ≈\u00A0${Money(4_500, AMD).text()}"

        // Do
        val actual = payeeRowSubtitle(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row has only refunds EXPECT subtitle without average ticket`() {
        // Prepare
        val row = bookWithOnlyRefund.payees(november).rows.single()
        val expected = "только возвраты"

        // Do
        val actual = payeeRowSubtitle(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refund exceeds expense of a row EXPECT subtitle without average ticket`() {
        // Prepare
        val row = refundExceedsExpense.payees(november).rows.single()
        val expected = "1 операция"

        // Do
        val actual = payeeRowSubtitle(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN picked row is not in the report EXPECT no pick and no operations`() {
        // Prepare
        val params = PayeesParams(pick = PayeePick(removed), pickedIn = november)
        val expected = Pair(null, null)

        // Do
        val data = payeesData(book, november, params)
        val actual = Pair(data.pick, data.ops)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN picked row is not in the report EXPECT the pick reported gone`() {
        // Prepare
        val params = PayeesParams(pick = PayeePick(removed), pickedIn = november)
        val expected = true

        // Do
        val actual = payeesData(book, november, params).pickGone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN picked row is in the report EXPECT the pick not reported gone`() {
        // Prepare
        val expected = false

        // Do
        val actual = payeesData(book, november, pickedShop).pickGone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is not in references EXPECT fallback name`() {
        // Prepare
        val expected = listOf("Shop", "Получатель удалён", "Без получателя")

        // Do
        val actual = listOf(payeeName(shop, refs), payeeName(removed, refs), payeeName(null, refs))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN coverage reported EXPECT operations with payee of all`() {
        // Prepare
        val report: PayeesReport = book.payees(november)
        val expected = "Получатель указан у 3 операций из 4"

        // Do
        val actual = payeesCoverageText(report)

        // Check
        assertEquals(expected, actual)
    }
}
