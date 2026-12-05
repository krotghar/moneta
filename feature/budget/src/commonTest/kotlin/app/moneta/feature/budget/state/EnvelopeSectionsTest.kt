package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))

private val daily = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000042"))
private val cleaning = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000043"))
private val gym = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000044"))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000045"))
private val taxi = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000046"))
private val music = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000047"))
private val gifts = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000048"))
private val uncategorized = CategoryId.UNCATEGORIZED

private val zero = Figure(Money(0, AMD), emptyList())
private val noMoney = Money(0, AMD)
private val dailyVisual = CategoryVisual("category", categoryColorOf(null, daily))
private val allocation5000 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, november, Money(5_000, AMD))))
private val carryover700 = Figure.of(AMD, listOf(BreakdownLine.CarryoverLine(food, october, Money(700, AMD))))
private val carryover1500 = Figure.of(AMD, listOf(BreakdownLine.CarryoverLine(gym, october, Money(1_500, AMD))))
private val expectedRegular = Figure.of(
    AMD,
    listOf(
        BreakdownLine.ExpectedRecurringLine(
            RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000051")),
            LocalDate(2026, 11, 20),
            Money(-400, AMD),
            null,
            Money(-400, AMD),
        ),
    ),
)
private val taxiSpent = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000061")), LocalDate(2026, 11, 5), OperationKind.EXPENSE, card, taxi,
    Money(-300, AMD), null, Money(-300, AMD),
)
private val taxiRefunded = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000062")), LocalDate(2026, 11, 6), OperationKind.INCOME, card, taxi,
    Money(300, AMD), null, Money(300, AMD),
)
private val cafeSpent = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000063")), LocalDate(2026, 11, 7), OperationKind.EXPENSE, card, cafe,
    Money(-900, AMD), null, Money(-900, AMD),
)
private val taxiActivity = Figure.of(AMD, listOf(taxiSpent, taxiRefunded))
private val cafeActivity = Figure.of(AMD, listOf(cafeSpent))

private val emptyCleaning = EnvelopeUi(cleaning, "Химчистка", daily, false, false, zero, zero, zero, zero, zero, false, false, CategoryVisual("category", categoryColorOf(null, cleaning)))
private val emptyUncategorized = EnvelopeUi(uncategorized, "Без категории", null, false, true, zero, zero, zero, zero, zero, false, false, CategoryVisual("category", categoryColorOf(null, uncategorized)))
private val emptyGifts = EnvelopeUi(gifts, "Подарки", null, false, false, zero, zero, zero, zero, zero, false, false, CategoryVisual("category", categoryColorOf(null, gifts)))
private val onlyAllocated = EnvelopeUi(food, "Продукты", daily, false, false, zero, allocation5000, zero, allocation5000, zero, false, false, CategoryVisual("category", categoryColorOf(null, food)))
private val onlyCarryover = EnvelopeUi(food, "Продукты", daily, false, false, carryover700, zero, zero, carryover700, zero, false, false, CategoryVisual("category", categoryColorOf(null, food)))
private val onlyExpected = EnvelopeUi(music, "Музыка", daily, false, false, zero, zero, zero, zero, expectedRegular, false, false, CategoryVisual("category", categoryColorOf(null, music)))
private val spentAndRefunded = EnvelopeUi(taxi, "Такси", daily, false, false, zero, zero, taxiActivity, zero, zero, false, false, CategoryVisual("category", categoryColorOf(null, taxi)))
private val overspent = EnvelopeUi(cafe, "Кафе", daily, false, false, zero, zero, cafeActivity, cafeActivity, zero, true, false, CategoryVisual("category", categoryColorOf(null, cafe)))
private val archivedWithCarryover = EnvelopeUi(gym, "Абонемент", daily, true, false, carryover1500, zero, zero, carryover1500, zero, false, false, CategoryVisual("category", categoryColorOf(null, gym)))

private val gymAllocated500 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(gym, november, Money(500, AMD))))
private val gymSpent500 = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000064")), LocalDate(2026, 11, 8), OperationKind.EXPENSE, card, gym,
    Money(-500, AMD), null, Money(-500, AMD),
)
private val gymActivity500 = Figure.of(AMD, listOf(gymSpent500))
private val gymAllocatedAndSpent = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(gym, november, Money(500, AMD)), gymSpent500))
private val gymOverspent = Figure.of(AMD, listOf(gymSpent500))
private val archivedSpentToZero = EnvelopeUi(gym, "Абонемент", daily, true, false, zero, gymAllocated500, gymActivity500, gymAllocatedAndSpent, zero, false, false, CategoryVisual("category", categoryColorOf(null, gym)))
private val archivedBeforeStart = EnvelopeUi(gym, "Абонемент", daily, true, false, null, gymAllocated500, zero, null, null, false, false, CategoryVisual("category", categoryColorOf(null, gym)))
private val archivedOnlyExpected = EnvelopeUi(gym, "Абонемент", daily, true, false, zero, zero, zero, zero, expectedRegular, false, false, CategoryVisual("category", categoryColorOf(null, gym)))
private val archivedOverspent = EnvelopeUi(gym, "Абонемент", daily, true, false, zero, zero, gymActivity500, gymOverspent, zero, true, false, CategoryVisual("category", categoryColorOf(null, gym)))
private val dailyOwnAllocation = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(daily, november, Money(2_000, AMD))))
private val dailyOwnWithMoney = EnvelopeUi(daily, "daily", null, false, false, zero, dailyOwnAllocation, zero, dailyOwnAllocation, zero, false, false, dailyVisual, role = EnvelopeRole.Pool)
private val dailyOwnEmpty = EnvelopeUi(daily, "daily", null, false, false, zero, zero, zero, zero, zero, false, false, dailyVisual, role = EnvelopeRole.Pool)
private val dailyOwnSpentToZeroActivity = Figure.of(AMD, listOf(BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000065")), LocalDate(2026, 11, 9), OperationKind.EXPENSE, card, daily,
    Money(-2_000, AMD), null, Money(-2_000, AMD),
)))
private val dailyOwnArchivedEmpty = EnvelopeUi(daily, "daily", null, true, false, zero, dailyOwnAllocation, dailyOwnSpentToZeroActivity, zero, zero, false, false, dailyVisual, role = EnvelopeRole.Pool)
private val archivedEmptyCleaning = EnvelopeUi(cleaning, "Химчистка", daily, true, false, zero, zero, zero, zero, zero, false, false, CategoryVisual("category", categoryColorOf(null, cleaning)))

class EnvelopeSectionsTest {

    @Test
    fun `WHEN envelope has no lines EXPECT it in quiet section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(emptyCleaning), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = emptyList(), quiet = listOf(EnvelopeSection(groups[0], listOf(emptyCleaning))))

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has only allocation EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(onlyAllocated), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(onlyAllocated))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has only carryover EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(onlyCarryover), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(onlyCarryover))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has only expected regular operation EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(onlyExpected), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(onlyExpected))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has spending fully refunded EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(spentAndRefunded), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(spentAndRefunded))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope is overspent EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(overspent), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(overspent))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope was allocated and spent to zero EXPECT it is hidden`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(archivedSpentToZero), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = emptyList(), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope is before the budget start EXPECT it is hidden`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(archivedBeforeStart), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = emptyList(), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has carryover EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(archivedWithCarryover), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(archivedWithCarryover))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has only expected regular operation EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(archivedOnlyExpected), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(archivedOnlyExpected))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope is overspent EXPECT it in main section`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(archivedOverspent), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(main = listOf(EnvelopeSection(groups[0], listOf(archivedOverspent))), quiet = emptyList())

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group has empty and live subcategories EXPECT group in both sections with own envelopes and subcategories flag`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(onlyAllocated, emptyCleaning), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = EnvelopeSections(
            main = listOf(EnvelopeSection(groups[0], listOf(onlyAllocated))),
            quiet = listOf(EnvelopeSection(groups[0], listOf(emptyCleaning))),
        )

        // Do
        val actual = envelopeSections(groups)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN groups mapped EXPECT order of groups and envelopes kept and empty uncategorized last in quiet section`() {
        // Prepare
        val groups = listOf(
            EnvelopeGroupUi(daily, "daily", listOf(emptyCleaning, onlyAllocated, onlyExpected), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney),
            EnvelopeGroupUi(gifts, "gifts", listOf(emptyGifts), false, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney),
            EnvelopeGroupUi(uncategorized, "uncategorized", listOf(emptyUncategorized), false, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney),
        )
        val expected = listOf(
            listOf(emptyCleaning.categoryId),
            listOf(gifts),
            listOf(uncategorized),
        )

        // Do
        val actual = envelopeSections(groups).quiet.map { section -> section.envelopes.map { it.categoryId } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN groups mapped EXPECT main section keeps envelope order of the group`() {
        // Prepare
        val groups = listOf(EnvelopeGroupUi(daily, "daily", listOf(onlyExpected, emptyCleaning, onlyAllocated), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney))
        val expected = listOf(music, food)

        // Do
        val actual = envelopeSections(groups).main.single().envelopes.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN groups mapped EXPECT every envelope in exactly one section and available sum unchanged`() {
        // Prepare
        val groups = listOf(
            EnvelopeGroupUi(daily, "daily", listOf(onlyAllocated, emptyCleaning, overspent, archivedWithCarryover, archivedSpentToZero), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney),
            EnvelopeGroupUi(uncategorized, "uncategorized", listOf(emptyUncategorized), false, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney),
        )
        val expected = listOf(food, cleaning, cafe, gym, uncategorized).map { it.value.toString() }.sorted() to 5_600L

        // Do
        val sections = envelopeSections(groups).let { (it.main + it.quiet).flatMap { section -> section.envelopes } }
        val actual = sections.map { it.categoryId.value.toString() }.sorted() to sections.mapNotNull { it.available?.total?.amountMinor }.sum()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no groups EXPECT two empty sections`() {
        // Prepare
        val expected = EnvelopeSections(main = emptyList(), quiet = emptyList())

        // Do
        val actual = envelopeSections(emptyList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope of a group has money and all subcategories are quiet EXPECT group in main with no rows and subcategories in quiet`() {
        // Prepare
        val group = EnvelopeGroupUi(daily, "daily", listOf(emptyCleaning), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney, own = dailyOwnWithMoney)
        val expected = EnvelopeSections(
            main = listOf(EnvelopeSection(group, emptyList())),
            quiet = listOf(EnvelopeSection(group, listOf(emptyCleaning))),
        )

        // Do
        val actual = envelopeSections(listOf(group))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope of a group is empty and all subcategories are quiet EXPECT group only in quiet`() {
        // Prepare
        val group = EnvelopeGroupUi(daily, "daily", listOf(emptyCleaning), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney, own = dailyOwnEmpty)
        val expected = EnvelopeSections(main = emptyList(), quiet = listOf(EnvelopeSection(group, listOf(emptyCleaning))))

        // Do
        val actual = envelopeSections(listOf(group))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope is archived without money and subcategories hidden archived EXPECT group in neither section`() {
        // Prepare
        val group = EnvelopeGroupUi(daily, "daily", listOf(archivedEmptyCleaning), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney, own = dailyOwnArchivedEmpty)
        val expected = EnvelopeSections(main = emptyList(), quiet = emptyList())

        // Do
        val actual = envelopeSections(listOf(group))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all subcategories are hidden archived and own envelope has no movement EXPECT group only in quiet as the parent row and counted`() {
        // Prepare
        val group = EnvelopeGroupUi(daily, "daily", listOf(archivedEmptyCleaning), true, dailyVisual, null, noMoney, noMoney, noMoney, emptyList(), noMoney, own = dailyOwnEmpty)
        val expected = EnvelopeSections(main = emptyList(), quiet = listOf(EnvelopeSection(group, emptyList()))) to 1

        // Do
        val sections = envelopeSections(listOf(group))
        val actual = sections to sections.quietCount

        // Check
        assertEquals(expected, actual)
    }
}
