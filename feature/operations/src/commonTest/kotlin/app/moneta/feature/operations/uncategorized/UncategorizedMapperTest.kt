package app.moneta.feature.operations.uncategorized

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.OperationId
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
import app.moneta.feature.operations.uncategorized.TODO_BADGE
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val yesterday = LocalDate(2026, 11, 29)
private val uncategorized = OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
private val debtSign = OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite)

private fun row(id: OperationId, title: String, subtitle: String, amount: Money, avatar: OperationAvatar, kind: AmountKind) =
    UncategorizedRow(id, OperationRowUi(title, subtitle, avatar, amount, kind, todo = TODO_BADGE))

private val pizzaExpense = Operation(
    firstOperationId, today, OperationDetails.Expense(usdCardId, 1_500, null, pizzeriaId), "ужин", emptySet(), null, null, null, meta,
)
private val transferOut = Operation(
    secondOperationId, today, OperationDetails.Transfer(cardId, 20_000, oldAccountId, 20_000, null), null, emptySet(), null, null, null, meta,
)
private val debtGiven = Operation(
    thirdOperationId, yesterday, OperationDetails.Debt(cardId, 5_000, DebtDirection.GIVEN, pizzeriaId), null, emptySet(), null, null, null, meta,
)
private val lines = listOf(
    BreakdownLine.OperationLine(firstOperationId, today, OperationKind.EXPENSE, usdCardId, null, Money(1_500, USD), null, Money(-5_850, AMD)),
    BreakdownLine.OperationLine(secondOperationId, today, OperationKind.TRANSFER, cardId, null, Money(20_000, AMD), null, Money(-20_000, AMD)),
    BreakdownLine.OperationLine(thirdOperationId, yesterday, OperationKind.DEBT, cardId, null, Money(5_000, AMD), null, Money(-5_000, AMD)),
)

class UncategorizedMapperTest {

    @Test
    fun `WHEN spending without category mapped EXPECT rows by day with the titles of the feed and total in the main currency`() {
        // Prepare
        val expected = UncategorizedUiState(
            count = 3,
            total = Money(30_850, AMD),
            days = listOf(
                UncategorizedDay(
                    RuDates.dayHeader(today, today),
                    listOf(
                        row(firstOperationId, "Без категории", "Пиццерия · Карта USD · ужин", Money(1_500, USD), uncategorized, AmountKind.Expense),
                        row(secondOperationId, "Карта Ameria → Старый счёт", "Перевод", Money(20_000, AMD), OperationAvatar.Transfer, AmountKind.Transfer),
                    ),
                    "≈ −59\u00A0֏",
                ),
                UncategorizedDay(
                    RuDates.dayHeader(yesterday, today),
                    listOf(row(thirdOperationId, "Долг · Пиццерия", "Карта Ameria", Money(5_000, AMD), debtSign, AmountKind.Expense)),
                    "−50\u00A0֏",
                ),
            ),
            ids = setOf(firstOperationId, secondOperationId, thirdOperationId),
            loaded = true,
        )

        // Do
        val actual = UncategorizedMapper.state(
            lines, listOf(pizzaExpense, transferOut, debtGiven), listOf(card, usdCard, oldAccount), emptyList(), listOf(pizzeria), emptyList(), today,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is left without category EXPECT empty state`() {
        // Prepare
        val expected = UncategorizedUiState(0, null, emptyList(), emptySet(), loaded = true)

        // Do
        val actual = UncategorizedMapper.state(emptyList(), listOf(pizzaExpense), listOf(card), emptyList(), listOf(pizzeria), emptyList(), today)

        // Check
        assertEquals(expected, actual)
    }
}
