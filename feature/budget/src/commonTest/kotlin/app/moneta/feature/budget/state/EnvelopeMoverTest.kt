package app.moneta.feature.budget.state

import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val december = YearMonth(2026, 12)
private const val SEP = "\u2006\u2060"

private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000051"))
private val bills = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000052"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000053"))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000054"))
private val gym = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000055"))
private val books = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000056"))

private fun amd(units: Long) = Money(units * 100, AMD)

private fun figure(money: Money) = Figure(money, emptyList())

private fun envelope(
    id: CategoryId,
    name: String,
    available: Money,
    parentId: CategoryId? = null,
    archived: Boolean = false,
    role: EnvelopeRole = EnvelopeRole.Plain,
    groupName: String? = null,
) = EnvelopeUi(
    categoryId = id,
    name = name,
    parentId = parentId,
    archived = archived,
    isUncategorized = false,
    carryover = figure(amd(0)),
    allocated = figure(available),
    activity = figure(amd(0)),
    available = figure(available),
    expected = figure(amd(0)),
    isOverspent = available.amountMinor < 0,
    expectedExceedsAvailable = false,
    visual = CategoryVisual("category", categoryColorOf(null, id)),
    role = role,
    groupName = groupName,
)

private fun group(id: CategoryId, name: String, children: List<EnvelopeUi>, own: EnvelopeUi? = null) = EnvelopeGroupUi(
    categoryId = id,
    name = name,
    envelopes = children,
    hasSubcategories = children.isNotEmpty(),
    visual = CategoryVisual("category", categoryColorOf(null, id)),
    available = null,
    allocated = amd(0),
    spent = amd(0),
    coveredTotal = amd(0),
    uncovered = emptyList(),
    uncoveredTotal = amd(0),
    own = own,
)

private val homeOwn = envelope(home, "Дом", amd(3_000), role = EnvelopeRole.Pool)
private val billsEnvelope = envelope(bills, "Коммуналка", amd(0), parentId = home, role = EnvelopeRole.Child, groupName = "Дом")
private val foodEnvelope = envelope(food, "Продукты", amd(12_000))
private val cafeEnvelope = envelope(cafe, "Кафе", amd(-5_000))
private val archivedEmpty = envelope(gym, "Абонемент", amd(0), archived = true)
private val archivedWithMoney = envelope(books, "Книги", amd(700), archived = true)

private val uncategorizedSpent = envelope(CategoryId.UNCATEGORIZED, "Без категории", amd(-2_000))
    .copy(isUncategorized = true, allocated = figure(amd(0)))
private val uncategorizedCarried = envelope(CategoryId.UNCATEGORIZED, "Без категории", amd(800))
    .copy(isUncategorized = true, allocated = figure(amd(0)), carryover = figure(amd(800)))
private val uncategorizedAllocated = envelope(CategoryId.UNCATEGORIZED, "Без категории", amd(500)).copy(isUncategorized = true)

private val state = BudgetUiState.Ready(
    month = december,
    startMonth = december,
    mainCurrency = AMD,
    isBeforeStart = false,
    free = figure(amd(48_000)),
    groups = listOf(
        group(home, "Дом", listOf(billsEnvelope), own = homeOwn),
        group(food, "Продукты", emptyList()).copy(envelopes = listOf(foodEnvelope)),
        group(cafe, "Кафе", emptyList()).copy(envelopes = listOf(cafeEnvelope)),
    ),
    envelopes = listOf(cafeEnvelope, foodEnvelope, billsEnvelope, homeOwn, archivedEmpty, archivedWithMoney),
    warnings = emptyList(),
    names = BudgetNames(emptyMap(), emptyMap()),
)

/** «Дом» gave all its own money away and «Коммуналка» is still 2 000 short. */
private val treeState = state.copy(
    groups = listOf(
        group(home, "Дом", listOf(envelope(bills, "Коммуналка", amd(-2_000), parentId = home, role = EnvelopeRole.Child, groupName = "Дом")), own = envelope(home, "Дом", amd(0), role = EnvelopeRole.Pool))
            .copy(uncoveredTotal = amd(2_000)),
    ),
    envelopes = listOf(envelope(home, "Дом", amd(0), role = EnvelopeRole.Pool)),
)

class EnvelopeMoverTest {

    @Test
    fun `WHEN ends listed EXPECT free money first then envelopes in list order and archived only with money`() {
        // Prepare
        val expected = listOf(
            MoveEndUi(MoveEnd.Free, "Свободные", null, amd(48_000), null),
            MoveEndUi(MoveEnd.Envelope(home), "Дом", "Группа", amd(3_000), homeOwn),
            MoveEndUi(MoveEnd.Envelope(bills), "Коммуналка", "Дом", amd(0), billsEnvelope),
            MoveEndUi(MoveEnd.Envelope(food), "Продукты", null, amd(12_000), foodEnvelope),
            MoveEndUi(MoveEnd.Envelope(cafe), "Кафе", null, amd(-5_000), cafeEnvelope),
            MoveEndUi(MoveEnd.Envelope(books), "Книги", null, amd(700), archivedWithMoney),
        )

        // Do
        val actual = EnvelopeMover.ends(state)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized has only spending EXPECT it is not an end`() {
        // Prepare
        val withUncategorized = state.copy(envelopes = state.envelopes + uncategorizedSpent)
        val expected = false

        // Do
        val actual = EnvelopeMover.ends(withUncategorized).any { it.end == MoveEnd.Envelope(CategoryId.UNCATEGORIZED) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money was once allocated to uncategorized EXPECT it is an end so the money can be moved out`() {
        // Prepare
        val withUncategorized = state.copy(envelopes = state.envelopes + uncategorizedAllocated)
        val expected = true

        // Do
        val actual = EnvelopeMover.ends(withUncategorized).any { it.end == MoveEnd.Envelope(CategoryId.UNCATEGORIZED) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is carried over to uncategorized EXPECT it is an end so the money can be moved out`() {
        // Prepare
        val withUncategorized = state.copy(envelopes = state.envelopes + uncategorizedCarried)
        val expected = true

        // Do
        val actual = EnvelopeMover.ends(withUncategorized).any { it.end == MoveEnd.Envelope(CategoryId.UNCATEGORIZED) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source chosen EXPECT the receiver is not offered`() {
        // Prepare
        val ends = EnvelopeMover.ends(state)
        val expected = listOf(MoveEnd.Free, MoveEnd.Envelope(home), MoveEnd.Envelope(bills), MoveEnd.Envelope(food), MoveEnd.Envelope(books))

        // Do
        val actual = EnvelopeMover.choices(ends, MoveEnd.Envelope(cafe)).map { it.end }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the other end is free money EXPECT free money is not offered`() {
        // Prepare
        val ends = EnvelopeMover.ends(state)
        val expected = false

        // Do
        val actual = EnvelopeMover.choices(ends, MoveEnd.Free).any { it.end == MoveEnd.Free }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened to cover and free money is enough EXPECT it the source of the overspending`() {
        // Prepare
        val expected = EnvelopeMove(december, MoveEnd.Free, MoveEnd.Envelope(cafe), text = "5000", seed = "5000")

        // Do
        val actual = EnvelopeMover.open(state, cafe, MoveIntent.Cover)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened to cover and free money is not enough EXPECT the source to be chosen`() {
        // Prepare
        val poor = state.copy(free = figure(amd(4_999)))
        val expected = EnvelopeMove(december, null, MoveEnd.Envelope(cafe), text = "5000", picking = MoveSide.From, seed = "5000")

        // Do
        val actual = EnvelopeMover.open(poor, cafe, MoveIntent.Cover)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened to cover from free money EXPECT it the source though not enough`() {
        // Prepare
        val poor = state.copy(free = figure(amd(4_999)))
        val expected = EnvelopeMove(december, MoveEnd.Free, MoveEnd.Envelope(cafe), text = "5000", seed = "5000")

        // Do
        val actual = EnvelopeMover.open(poor, cafe, MoveIntent.Cover, fromFree = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened to take EXPECT the envelope the receiver and the source to be chosen with no amount`() {
        // Prepare
        val expected = EnvelopeMove(december, null, MoveEnd.Envelope(food), text = "", picking = MoveSide.From)

        // Do
        val actual = EnvelopeMover.open(state, food, MoveIntent.Take)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened to take into an overspent envelope EXPECT its overspending offered`() {
        // Prepare
        val expected = EnvelopeMove(december, null, MoveEnd.Envelope(cafe), text = "5000", picking = MoveSide.From, seed = "5000")

        // Do
        val actual = EnvelopeMover.open(state, cafe, MoveIntent.Take)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened to give EXPECT envelope is source with no amount and receiver is chosen first`() {
        // Prepare
        val expected = EnvelopeMove(december, from = MoveEnd.Envelope(food), to = null, text = "", picking = MoveSide.To)

        // Do
        val actual = EnvelopeMover.open(state, food, MoveIntent.Give)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN receiver overspent and source has money EXPECT overspending and all chips`() {
        // Prepare
        val ends = EnvelopeMover.ends(state)
        val expected = listOf(
            MoveChip(MoveChipKind.CoverOverspending, "перерасход · 5${SEP}000", amd(5_000)),
            MoveChip(MoveChipKind.All, "всё · 12${SEP}000", amd(12_000)),
        )

        // Do
        val actual = EnvelopeMover.chips(EnvelopeMover.find(ends, MoveEnd.Envelope(food)), EnvelopeMover.find(ends, MoveEnd.Envelope(cafe)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source has no money and receiver is not overspent EXPECT no chips`() {
        // Prepare
        val ends = EnvelopeMover.ends(state)
        val expected = emptyList<MoveChip>()

        // Do
        val actual = EnvelopeMover.chips(EnvelopeMover.find(ends, MoveEnd.Envelope(bills)), EnvelopeMover.find(ends, MoveEnd.Envelope(food)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more moved than the envelope has EXPECT warning with what it becomes`() {
        // Prepare
        val from = EnvelopeMover.find(EnvelopeMover.ends(state), MoveEnd.Envelope(food))
        val expected = MoveWarning.EnvelopeMinus("Продукты", amd(-2_500))

        // Do
        val actual = EnvelopeMover.warning(from, amd(14_500))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more moved than free money has EXPECT free money warning`() {
        // Prepare
        val from = EnvelopeMover.find(EnvelopeMover.ends(state), MoveEnd.Free)
        val expected = MoveWarning.FreeMinus(amd(-2_000))

        // Do
        val actual = EnvelopeMover.warning(from, amd(50_000))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all the source has moved EXPECT no warning`() {
        // Prepare
        val from = EnvelopeMover.find(EnvelopeMover.ends(state), MoveEnd.Envelope(food))
        val expected: MoveWarning? = null

        // Do
        val actual = EnvelopeMover.warning(from, amd(12_000))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount is zero EXPECT no amount`() {
        // Prepare
        val expected: Money? = null

        // Do
        val actual = EnvelopeMover.amountOf("0", AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ends and amount are set EXPECT move can be saved`() {
        // Prepare
        val expected = listOf(true, false, false, false)

        // Do
        val actual = listOf(
            EnvelopeMover.canSave(MoveEnd.Envelope(food), MoveEnd.Envelope(cafe), amd(1_000)),
            EnvelopeMover.canSave(MoveEnd.Envelope(food), null, amd(1_000)),
            EnvelopeMover.canSave(MoveEnd.Envelope(food), MoveEnd.Envelope(food), amd(1_000)),
            EnvelopeMover.canSave(MoveEnd.Free, MoveEnd.Free, amd(1_000)),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN receiver is parent money with uncovered subcategories EXPECT overspending chip covers them`() {
        // Prepare
        val to = EnvelopeMover.ends(treeState).first { it.end == MoveEnd.Envelope(home) }
        val expected = listOf(MoveChip(MoveChipKind.CoverOverspending, "перерасход · 2${SEP}000", amd(2_000)))

        // Do
        val actual = EnvelopeMover.chips(null, to)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved to parent money with uncovered subcategories EXPECT they are covered first`() {
        // Prepare
        val to = EnvelopeMover.ends(treeState).first { it.end == MoveEnd.Envelope(home) }
        val expected = listOf(amd(0), amd(1_000))

        // Do
        val actual = listOf(EnvelopeMover.receiverAfter(to, amd(2_000)), EnvelopeMover.receiverAfter(to, amd(3_000)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an archived group could not cover a subcategory EXPECT it an end that takes the money for it`() {
        // Prepare
        val own = envelope(home, "Дом", amd(0), archived = true, role = EnvelopeRole.Pool)
        val archivedTree = treeState.copy(
            groups = treeState.groups.map { it.copy(own = own) },
            envelopes = listOf(own),
        )
        val expected = "2000"

        // Do
        val actual = EnvelopeMover.open(archivedTree, home, MoveIntent.Cover, fromFree = true)
            .takeIf { EnvelopeMover.find(EnvelopeMover.ends(archivedTree), it.to) != null }?.text

        // Check
        assertEquals(expected, actual)
    }
}
