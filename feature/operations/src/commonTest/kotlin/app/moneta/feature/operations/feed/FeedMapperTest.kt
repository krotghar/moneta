package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.designsystem.mapping.tagColorOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.rates.Conversion
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val accounts = listOf(card, usdCard)
private val categories = listOf(food, cafe, taxi, salary)
private val payees = listOf(pizzeria)
private val tags = listOf(homeTag, tripTag)

private val noRates: FeedRates? = null
private val convertedToDrams: FeedRates = { _, target, _ -> Conversion.Converted(Money(310_000, target), emptyList()) }
private val missingRate: FeedRates = { amount, _, date -> Conversion.MissingRate(amount.currency, date) }

private val cafeExpense = Operation(
    id = firstOperationId,
    date = today,
    details = OperationDetails.Expense(cardId, 450_000, cafeId, pizzeriaId),
    comment = "обед",
    tagIds = emptySet(),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = meta,
)
private val bareCafe = cafe.copy(icon = null)
private val uncategorizedExpense = cafeExpense.copy(details = OperationDetails.Expense(cardId, 1_000, null, null), comment = null)
private val cafeRefund = cafeExpense.copy(
    details = OperationDetails.Income(cardId, 120_000, cafeId, pizzeriaId),
    comment = null,
)
private val salaryIncome = cafeExpense.copy(details = OperationDetails.Income(cardId, 900_000, salaryId, null), comment = null)
private val currencyTransfer = cafeExpense.copy(
    details = OperationDetails.Transfer(usdCardId, 50_000, cardId, 19_375_000, null),
    comment = null,
)
private val sameCurrencyTransfer = cafeExpense.copy(
    details = OperationDetails.Transfer(cardId, 5_000, oldAccountId, 5_000, null),
    comment = "накопления",
)
private val usdExpense = cafeExpense.copy(details = OperationDetails.Expense(usdCardId, 1_000, taxiId, null), comment = null)
private val recurringExpense = cafeExpense.copy(
    details = OperationDetails.Expense(cardId, 800_000, taxiId, null),
    comment = null,
    recurringOperationId = recurringId,
)
private val taggedExpense = cafeExpense.copy(
    details = OperationDetails.Expense(cardId, 1_000, taxiId, null),
    comment = null,
    tagIds = setOf(tripTagId, homeTagId),
)
private val yesterdayExpense = uncategorizedExpense.copy(id = secondOperationId, date = LocalDate(2026, 11, 29))
private val olderExpense = uncategorizedExpense.copy(id = thirdOperationId, date = LocalDate(2026, 11, 28))

class FeedMapperTest {

    @Test
    fun `WHEN operations of different days EXPECT one group per day with day headers`() {
        // Prepare
        val operations = listOf(cafeExpense, uncategorizedExpense.copy(id = secondOperationId), yesterdayExpense.copy(id = thirdOperationId), olderExpense.copy(id = firstOperationId))
        val expected = listOf("Сегодня, 30 ноября", "Вчера, 29 ноября", "28 ноября, суббота")

        // Do
        val actual = FeedMapper.map(operations, accounts, categories, payees, tags, AMD, noRates, today, emptySet()).map { it.header }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense with category payee and comment EXPECT row with path avatar and joined subtitle`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Кафе",
            subtitle = "Пиццерия · Карта Ameria · обед",
            mark = null,
            avatar = OperationAvatar.Category("local_cafe", CategoryColor.Green),
            amount = Money(450_000, AMD),
            accountAmount = Money(450_000, AMD),
            amountKind = AmountKind.Expense,
            secondary = null,
            secondaryPrefix = "≈",
            tags = emptyList(),
        )

        // Do
        val actual = FeedMapper.map(listOf(cafeExpense), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is reconciled EXPECT row marked reconciled`() {
        // Prepare
        val expected = true

        // Do
        val actual = FeedMapper.map(listOf(cafeExpense.copy(reconciled = true)), accounts, categories, payees, tags, AMD, noRates, today, emptySet())
            .single().rows.single().reconciled

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense without category EXPECT uncategorized title and placeholder avatar`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Без категории",
            subtitle = "Карта Ameria",
            mark = null,
            avatar = OperationAvatar.Category("help", CategoryColor.Graphite),
            amount = Money(1_000, AMD),
            accountAmount = Money(1_000, AMD),
            amountKind = AmountKind.Expense,
            secondary = null,
            secondaryPrefix = "≈",
            tags = emptyList(),
            isUncategorized = true,
        )

        // Do
        val actual = FeedMapper.map(listOf(uncategorizedExpense), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with expense category EXPECT refund row into envelope`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Кафе",
            subtitle = "Пиццерия · Карта Ameria",
            mark = OperationMark.Refund,
            avatar = OperationAvatar.Category("local_cafe", CategoryColor.Green),
            amount = Money(120_000, AMD),
            accountAmount = Money(120_000, AMD),
            amountKind = AmountKind.Income,
            secondary = null,
            secondaryPrefix = "≈",
            tags = emptyList(),
        )

        // Do
        val actual = FeedMapper.map(listOf(cafeRefund), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with income category EXPECT plain income row`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Зарплата",
            subtitle = "Карта Ameria",
            mark = null,
            avatar = OperationAvatar.Category("payments", CategoryColor.Ochre),
            amount = Money(900_000, AMD),
            accountAmount = Money(900_000, AMD),
            amountKind = AmountKind.Income,
            secondary = null,
            secondaryPrefix = "≈",
            tags = emptyList(),
        )

        // Do
        val actual = FeedMapper.map(listOf(salaryIncome), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies EXPECT rate subtitle and credited amount as second line`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Карта USD → Карта Ameria",
            subtitle = "курс 387,50",
            mark = null,
            avatar = OperationAvatar.Transfer,
            amount = Money(50_000, USD),
            accountAmount = Money(50_000, USD),
            amountKind = AmountKind.Transfer,
            secondary = Money(19_375_000, AMD),
            secondaryPrefix = "→",
            tags = emptyList(),
        )

        // Do
        val actual = FeedMapper.map(listOf(currencyTransfer), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer in one currency with comment EXPECT no rate and no second line`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Карта Ameria → Старый счёт",
            subtitle = "накопления",
            mark = null,
            avatar = OperationAvatar.Transfer,
            amount = Money(5_000, AMD),
            accountAmount = Money(5_000, AMD),
            amountKind = AmountKind.Transfer,
            secondary = null,
            secondaryPrefix = "→",
            tags = emptyList(),
        )

        // Do
        val actual = FeedMapper.map(listOf(sameCurrencyTransfer), listOf(card, oldAccount), categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer has nothing to say under it EXPECT the word of its kind`() {
        // Prepare
        val expected = "Перевод"

        // Do
        val actual = FeedMapper.map(listOf(sameCurrencyTransfer.copy(comment = null)), listOf(card, oldAccount), categories, payees, tags, AMD, noRates, today, emptySet())
            .single().rows.single().subtitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name of a subcategory has a slash inside EXPECT it whole and without the group`() {
        // Prepare
        val expected = "Кафе / бар"

        // Do
        val actual = FeedMapper.map(listOf(cafeExpense), accounts, listOf(food, cafe.copy(name = "Кафе / бар")), payees, tags, AMD, noRates, today, emptySet())
            .single().rows.single().title

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign currency expense and rate is available EXPECT converted amount in main currency`() {
        // Prepare
        val expected = Money(310_000, AMD)

        // Do
        val actual = FeedMapper.map(listOf(usdExpense), accounts, categories, payees, tags, AMD, convertedToDrams, today, emptySet())
            .single().rows.single().secondary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign currency expense and rate is missing EXPECT no converted amount`() {
        // Prepare
        val expected: Money? = null

        // Do
        val actual = FeedMapper.map(listOf(usdExpense), accounts, categories, payees, tags, AMD, missingRate, today, emptySet())
            .single().rows.single().secondary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense in main currency EXPECT no converted amount even with rates`() {
        // Prepare
        val expected: Money? = null

        // Do
        val actual = FeedMapper.map(listOf(cafeExpense), accounts, categories, payees, tags, AMD, convertedToDrams, today, emptySet())
            .single().rows.single().secondary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense is in a subcategory without icon EXPECT avatar with the parent icon and color`() {
        // Prepare
        val expected = OperationAvatar.Category("restaurant", CategoryColor.Green)

        // Do
        val actual = FeedMapper.map(listOf(cafeExpense), accounts, listOf(food, bareCafe), payees, tags, AMD, noRates, today, emptySet())
            .single().rows.single().avatar

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posted recurring operation EXPECT planned icon and recurring subtitle`() {
        // Prepare
        val expected = FeedRow(
            operationId = firstOperationId,
            title = "Такси",
            subtitle = "Карта Ameria",
            mark = OperationMark.Recurring,
            avatar = OperationAvatar.Category("category", categoryColorOf(null, taxiId)),
            amount = Money(800_000, AMD),
            accountAmount = Money(800_000, AMD),
            amountKind = AmountKind.Expense,
            secondary = null,
            secondaryPrefix = "≈",
            tags = emptyList(),
        )

        // Do
        val actual = FeedMapper.map(listOf(recurringExpense), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation posted from a one-time rule EXPECT an ordinary row without recurring mark`() {
        // Prepare
        val expected = "Карта Ameria" to null

        // Do
        val row = FeedMapper.map(listOf(recurringExpense), accounts, categories, payees, tags, AMD, noRates, today, oneTimeRules = setOf(recurringId))
            .single().rows.single()
        val actual = row.subtitle to row.mark

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has tags EXPECT labels sorted by name with stable colors`() {
        // Prepare
        val expected = listOf(
            TagLabel("Поездка", tagColorOf(tripTagId)),
            TagLabel("для дома", tagColorOf(homeTagId)),
        )

        // Do
        val actual = FeedMapper.map(listOf(taggedExpense), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single().tags

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense has an original amount EXPECT original as the amount and account amount after an arrow`() {
        // Prepare
        val operation = cafeExpense.copy(
            details = OperationDetails.Expense(cardId, 972_500, cafeId, null, Money(2_500, USD), ConversionSource.BANK_NONCASH),
            comment = null,
        )
        val expected = Triple(Money(2_500, USD), Money(972_500, AMD), "→")

        // Do
        val row = FeedMapper.map(listOf(operation), accounts, categories, payees, tags, AMD, convertedToDrams, today, emptySet()).single().rows.single()
        val actual = Triple(row.amount, row.secondary, row.secondaryPrefix)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planned expense has an original amount EXPECT planned amount in the account currency`() {
        // Prepare
        val operation = cafeExpense.copy(
            details = OperationDetails.Expense(cardId, 972_500, cafeId, null, Money(2_500, USD), ConversionSource.BANK_NONCASH),
            comment = null,
        )
        val expected = Money(972_500, AMD)

        // Do
        val actual = FeedMapper.planned(listOf(operation), accounts, categories, payees, tags, today, emptySet()).single().amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is the alert of an overspent envelope EXPECT envelope line on its row`() {
        // Prepare
        val expected = "конверт " + formatAmount(Money(-320_000, AMD), AmountSign.Auto)

        // Do
        val actual = FeedMapper.map(
            listOf(cafeExpense), accounts, categories, payees, tags, AMD, noRates, today, emptySet(),
            alerts = mapOf(firstOperationId to Money(-320_000, AMD)),
        ).single().rows.single().alert

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day has spending EXPECT its total on the day`() {
        // Prepare
        val expected = formatAmount(Money(451_000, AMD), AmountSign.Minus)

        // Do
        val actual = FeedMapper.map(
            listOf(cafeExpense, uncategorizedExpense.copy(id = secondOperationId), salaryIncome.copy(id = thirdOperationId)),
            accounts, categories, payees, tags, AMD, noRates, today, emptySet(),
        ).single().total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income without category EXPECT no uncategorized flag`() {
        // Prepare
        val income = uncategorizedExpense.copy(details = OperationDetails.Income(cardId, 1_000, null, null))
        val expected = false

        // Do
        val actual = FeedMapper.map(listOf(income), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single().isUncategorized

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt is mapped EXPECT the debt flag`() {
        // Prepare
        val debt = uncategorizedExpense.copy(details = OperationDetails.Debt(cardId, 1_000, DebtDirection.GIVEN, pizzeriaId))
        val expected = true

        // Do
        val actual = FeedMapper.map(listOf(debt), accounts, categories, payees, tags, AMD, noRates, today, emptySet()).single().rows.single().isDebt

        // Check
        assertEquals(expected, actual)
    }
}
