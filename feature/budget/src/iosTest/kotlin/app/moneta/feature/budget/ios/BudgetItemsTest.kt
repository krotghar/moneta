package app.moneta.feature.budget.ios

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.designsystem.component.KeypadKey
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
import app.moneta.feature.budget.state.BudgetUiMapper
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.MoveEnd
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.NIL))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000051"))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000052"))
private val cat = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000053"))
private val books = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000054"))
private val old = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000055"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val categories = listOf(
    Category(food, null, "Еда", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(cafe, food, "Кафе", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(cat, null, "Кот", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(books, null, "Книги", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(old, null, "Поездки", CategoryKind.EXPENSE, true, false, null, null, null, meta),
)

private fun drams(amount: Long) = Money(amount * 100, AMD)

private fun figure(vararg lines: BreakdownLine) = Figure.of(AMD, lines.toList())

private fun spent(category: CategoryId, amount: Long, number: Int = 1) = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-0000000001${number.toString().padStart(2, '0')}")),
    LocalDate(2026, 12, number), OperationKind.EXPENSE, card, category, drams(-amount), null, drams(-amount),
)

/** [covered] — from the group for a subcategory, to one for the own money of a group. */
private fun envelope(id: CategoryId, allocated: Long, spent: Long, covered: BreakdownLine? = null): Envelope {
    val put = figure(BreakdownLine.AllocationLine(id, december, drams(allocated)))
    val activity = if (spent == 0L) figure() else figure(spent(id, spent))
    val coverage = if (covered == null) figure() else figure(covered)
    return Envelope(id, figure(), put, activity, Figure(put.total + activity.total + coverage.total, put.lines + activity.lines + coverage.lines), figure(), coverage)
}

private fun month(free: Long, vararg envelopes: Envelope) = BudgetUiMapper.budget(
    BudgetSnapshot.Ready(BudgetMonth.Active(december, AMD, november, figure(BreakdownLine.PreviousFreeLine(november, drams(free))), envelopes.toList(), emptyList())),
    categories,
    emptyList(),
) as BudgetUiState.Ready

private val ordinary = month(1_000, envelope(food, 500, 0), envelope(cafe, 100, 60), envelope(cat, 50, 0), envelope(books, 20, 5))

class BudgetItemsTest {
    private val opened = mutableListOf<IosBudgetStep>()
    private val month = MonthActions(opened::add, {}, {}, {}, {}, {})
    private val details = DetailsActions(inSheet = false, opened::add, {}, { _, _ -> }, {})

    /** The items as they are read: a title, or a title with a value. */
    private fun List<BudgetItem>.read(): List<String> = mapNotNull { item ->
        when (item) {
            is BudgetItem.Line -> "${item.ui.title} ${item.ui.value}".trim()
            is BudgetItem.Envelope -> "${item.ui.title} ${item.ui.value}"
            is BudgetItem.Header -> "# ${item.title} ${item.total.orEmpty()}".trim()
            is BudgetItem.Free -> "${item.label} ${item.amount} [${item.button.title}]"
            is BudgetItem.Hero -> "${item.label.orEmpty()} ${item.amount}".trim()
            is BudgetItem.Toggle -> item.title
            is BudgetItem.Buttons -> item.buttons.joinToString(" ") { "[${it.title}]" }
            is BudgetItem.Empty -> "${item.title} [${item.button?.title}]"
            else -> null
        }?.replace("\u2006\u2060", " ")?.replace('\u00A0', ' ')
    }

    @Test
    fun `WHEN month shown EXPECT groups titled and categories without a group in one card`() {
        // Prepare
        val expected = listOf(
            "Свободно 1 000 ֏ [Распределить]", "# Еда 540 ֏", "Кафе 40 ֏", "Книги 15 ֏", "Кот 50 ֏", "Новая категория",
        )

        // Do
        val actual = monthItems(ordinary, december, quietOpen = false, month).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a part of the spending came back EXPECT it taken off the total`() {
        // Prepare
        val base = envelope(cat, 50_000, 0)
        val activity = figure(spent(cat, 10_000), spent(cat, -2_000, number = 2))
        val state = month(1_000, base.copy(activity = activity, available = Figure(base.allocated.total + activity.total, base.allocated.lines + activity.lines)))
        val expected = "8 000 ֏"

        // Do
        val actual = monthItems(state, december, quietOpen = false, month).filterIsInstance<BudgetItem.Totals>().single().totals.toMap()["Потрачено"]

        // Check
        assertEquals(expected, actual?.replace("\u2006\u2060", " ")?.replace('\u00A0', ' '))
    }

    @Test
    fun `WHEN more is allocated than there is EXPECT the lack without a minus`() {
        // Prepare
        val expected = "Не хватает 700 ֏ [Уменьшить]"

        // Do
        val actual = monthItems(month(-700), december, quietOpen = false, month).read().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one envelope is over EXPECT its row to open the amount and the button the move`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80))
        val expected = listOf(IosBudgetStep.envelope(cat), IosBudgetStep.move(cat))
        val row = monthItems(state, december, quietOpen = false, month).filterIsInstance<BudgetItem.Line>().first { it.key == "over" }.ui

        // Do
        row.onClick!!()
        row.button!!.run()
        val actual = opened.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes are over EXPECT their number and sum in one row`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80), envelope(books, 0, 5))
        val expected = "Перерасход · 2 конверта, 35 драмов"

        // Do
        val actual = monthItems(state, december, quietOpen = false, month).filterIsInstance<BudgetItem.Line>().first { it.key == "over" }.ui.spoken.replace('\u00A0', ' ')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group covered an envelope EXPECT it said in the row and in the breakdown of both`() {
        // Prepare
        val state = month(
            0,
            envelope(food, 500, 0, BreakdownLine.CoveredChildLine(food, cafe, december, drams(-30))),
            envelope(cafe, 100, 130, BreakdownLine.CoveredFromGroupLine(cafe, food, december, drams(30))),
        )
        val expected = listOf("покрыто родителем 30 ֏", "Покрыто родителем +30 ֏", "Покрыли перерасход −30 ֏")

        // Do
        val row = monthItems(state, december, quietOpen = false, month).filterIsInstance<BudgetItem.Envelope>().single { it.ui.title == "Кафе" }.ui.subtitle
        val actual = listOf(row.replace('\u00A0', ' ')) +
            detailsItems(state, cafe, december, details).read().filter { it.startsWith("Покрыт") || it.startsWith("Покрыл") } +
            detailsItems(state, food, december, details).read().filter { it.startsWith("Покрыт") || it.startsWith("Покрыл") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group opened EXPECT its envelopes then its own money and all the operations`() {
        // Prepare
        val expected = listOf(
            "Осталось на декабрь 540 ֏", "[Перевести] [Изменить сумму]", "Кафе 40 ֏",
            "# Свои деньги группы 500 ֏", "Осталось с ноября 0 ֏", "Распределено +500 ֏", "Потрачено 0 ֏", "# Операции", "Кафе −60 ֏",
        )

        // Do
        val actual = detailsItems(ordinary, food, december, details).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group itself has nothing EXPECT no word of its own money and the uncovered minus still there`() {
        // Prepare
        val state = month(1_000, envelope(food, 0, 0), envelope(cafe, 100, 130))
        val expected = listOf("Перерасход 30 ֏", "[Покрыть] [Изменить сумму]", "Кафе −30 ֏", "# Операции", "Кафе −130 ֏")

        // Do
        val actual = detailsItems(state, food, december, details).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN breakdown lies over a form EXPECT no buttons and no way out of it`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80))
        val inSheet = DetailsActions(inSheet = true, opened::add, {}, { _, _ -> }, {})
        val expected = listOf("Перерасход 30 ֏", "Осталось с ноября 0 ֏", "Распределено +50 ֏", "Потрачено −80 ֏", "# Операции", "Кот −80 ֏") to emptyList<String>()

        // Do
        val items = detailsItems(state, cat, december, inSheet)
        val actual = items.read() to items.filterIsInstance<BudgetItem.Line>().filter { it.ui.onClick != null }.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another month is shown EXPECT no spending offered from it`() {
        // Prepare
        val expected = listOf("Подробнее", "Перевести")

        // Do
        val actual = monthItems(ordinary, january, quietOpen = false, month).filterIsInstance<BudgetItem.Envelope>().first().ui.actions.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money opened EXPECT incomes shown even when there are none`() {
        // Prepare
        val expected = listOf("1 000 ֏", "Осталось с ноября +1 000 ֏", "Доходы 0 ֏")

        // Do
        val actual = freeItems(ordinary).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not started EXPECT a button for the current month`() {
        // Prepare
        val expected = listOf("Бюджет ещё не начат [Начать с декабря]")

        // Do
        val actual = notStartedItems(BudgetUiState.NotConfigured(missingMainCurrency = false, missingStartMonth = true), december, month).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN level counted EXPECT what is left of what there was`() {
        // Prepare
        val expected = listOf(0.4f, 0f, 1f, 0f)

        // Do
        val actual = listOf(levelOf(drams(40), drams(-60)), levelOf(drams(0), drams(-60)), levelOf(drams(40), drams(0)), levelOf(drams(-10), drams(-60)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope opened EXPECT its money returned from the current month on only`() {
        // Prepare
        val state = month(1_000, envelope(old, 50, 10))
        val expected = listOf(listOf("[Вернуть в «Свободно»]"), listOf("[Вернуть в «Свободно»]"), emptyList())

        // Do
        val actual = listOf(december, november, january).map { current -> detailsItems(state, old, current, details).read().filter { it.startsWith("[") } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has money EXPECT no move offered for it`() {
        // Prepare
        val state = month(1_000, envelope(old, 50, 10))
        val expected = listOf("Подробнее")

        // Do
        val actual = monthItems(state, december, quietOpen = false, month).filterIsInstance<BudgetItem.Envelope>().single().ui.actions.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN move opened EXPECT the lack taken from free money if there is enough of it`() {
        // Prepare
        val expected = listOf(MoveEnd.Free to "30", null to "30", MoveEnd.Envelope(books) to "")

        // Do
        val actual = listOf(month(30, envelope(cat, 50, 80)) to cat, month(29, envelope(cat, 50, 80)) to cat, ordinary to books)
            .map { (state, id) -> openedMove(state, id).let { it.from to it.text } }

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the source of a move is gone EXPECT it not to be saved`() {
        // Prepare
        val typed = EnvelopeMove(december, MoveEnd.Envelope(books), MoveEnd.Free, "5")
        val expected = listOf(true, false)

        // Do
        val actual = listOf(canSave(ordinary, typed), canSave(month(1_000, envelope(cat, 50, 0)), typed))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit typed after a quick amount EXPECT it to replace the amount`() {
        // Prepare
        val expected = listOf("7", "73", "8")

        // Do
        val first = Typing().press(KeypadKey.Digit(7), drams(500))
        val second = first.press(KeypadKey.Digit(3), drams(500))
        val actual = listOf(first, second, second.offer(drams(40_000)).press(KeypadKey.Digit(8), drams(500))).map { it.text }

        // Check
        assertEquals<List<String?>>(expected, actual)
    }

    @Test
    fun `WHEN month is before the start EXPECT spending over the plan not called overspending`() {
        // Prepare
        val reference = ReferenceEnvelope(cat, figure(BreakdownLine.AllocationLine(cat, december, drams(50))), figure(spent(cat, 80)))
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(BudgetMonth.BeforeStart(december, AMD, january, listOf(reference), emptyList())), categories, emptyList(),
        ) as BudgetUiState.Ready
        val expected = listOf("Осталось по плану −30 ֏", "Кот −30 ֏") to false

        // Do
        val row = monthItems(state, january, quietOpen = false, month).filterIsInstance<BudgetItem.Envelope>()
        val actual = (detailsItems(state, cat, january, details).read().take(1) + row.read()) to row.single().ui.alarm

        // Check
        assertEquals(expected, actual)
    }
}
