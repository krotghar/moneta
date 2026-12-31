package app.moneta.feature.operations.uncategorized

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.operations.feed.AMD
import app.moneta.feature.operations.feed.USD
import app.moneta.feature.operations.feed.card
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.firstOperationId
import app.moneta.feature.operations.feed.meta
import app.moneta.feature.operations.feed.oldAccount
import app.moneta.feature.operations.feed.oldAccountId
import app.moneta.feature.operations.feed.pizzeria
import app.moneta.feature.operations.feed.pizzeriaId
import app.moneta.feature.operations.feed.secondOperationId
import app.moneta.feature.operations.feed.thirdOperationId
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.usdCard
import app.moneta.feature.operations.feed.usdCardId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val yesterday = LocalDate(2026, 11, 29)
/** Not among the payees: the debt row falls back to its kind. */
private val unknownCounterparty = PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b9"))

private val pizzaExpense = Operation(
    firstOperationId, today, OperationDetails.Expense(usdCardId, 1_500, null, pizzeriaId), "ужин", emptySet(), null, null, null, meta,
)
private val transferOut = Operation(
    secondOperationId, today, OperationDetails.Transfer(cardId, 20_000, oldAccountId, 20_000, null), null, emptySet(), null, null, null, meta,
)
private val debtGiven = Operation(
    thirdOperationId, yesterday, OperationDetails.Debt(cardId, 5_000, DebtDirection.GIVEN, unknownCounterparty), null, emptySet(), null, null, null, meta,
)
private val lines = listOf(
    BreakdownLine.OperationLine(firstOperationId, today, OperationKind.EXPENSE, usdCardId, null, Money(1_500, USD), null, Money(-5_850, AMD)),
    BreakdownLine.OperationLine(secondOperationId, today, OperationKind.TRANSFER, cardId, null, Money(20_000, AMD), null, Money(-20_000, AMD)),
    BreakdownLine.OperationLine(thirdOperationId, yesterday, OperationKind.DEBT, cardId, null, Money(5_000, AMD), null, Money(-5_000, AMD)),
)

class UncategorizedMapperTest {

    @Test
    fun `WHEN spending without category mapped EXPECT rows by day with payee or kind titles and total in the main currency`() {
        // Prepare
        val expected = UncategorizedUiState(
            count = 3,
            total = Money(30_850, AMD),
            days = listOf(
                UncategorizedDay(
                    RuDates.dayHeader(today, today),
                    listOf(
                        UncategorizedRow(firstOperationId, "Без категории", "Пиццерия · Карта USD · ужин", Money(1_500, USD)),
                        UncategorizedRow(secondOperationId, "Перевод на «Старый счёт»", "Карта Ameria", Money(20_000, AMD)),
                    ),
                    "≈ −59\u00A0֏",
                ),
                UncategorizedDay(
                    RuDates.dayHeader(yesterday, today),
                    listOf(UncategorizedRow(thirdOperationId, "Дал в долг", "Карта Ameria", Money(5_000, AMD))),
                    "−50\u00A0֏",
                ),
            ),
            ids = setOf(firstOperationId, secondOperationId, thirdOperationId),
            loaded = true,
        )

        // Do
        val actual = UncategorizedMapper.state(
            lines, listOf(pizzaExpense, transferOut, debtGiven), listOf(card, usdCard, oldAccount), listOf(pizzeria), today,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is left without category EXPECT empty state`() {
        // Prepare
        val expected = UncategorizedUiState(0, null, emptyList(), emptySet(), loaded = true)

        // Do
        val actual = UncategorizedMapper.state(emptyList(), listOf(pizzaExpense), listOf(card), listOf(pizzeria), today)

        // Check
        assertEquals(expected, actual)
    }
}
