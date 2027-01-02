package app.moneta.feature.budget.ios

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.content.freeLabel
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
import app.moneta.feature.budget.state.MoveIntent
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
    private val called = mutableListOf<String>()
    private val month = MonthActions(
        opened::add, {}, {}, {}, {}, {}, { called += "toggle" }, { called += "categories" }, { called += "currency" },
    )
    private val details = DetailsActions(overAmount = false, opened::add, {}, { _, _ -> }, { _, _ -> })

    /** The items as they are read: a title, or a title with a value. */
    private fun List<BudgetItem>.read(): List<String> = mapNotNull { item ->
        when (item) {
            is BudgetItem.Line -> "${item.ui.title} ${item.ui.value}".trim()
            is BudgetItem.Envelope -> "${item.row.title} ${item.row.amount.shown()}"
            is BudgetItem.Header -> "# ${item.title} ${item.total.orEmpty()}".trim()
            is BudgetItem.Free -> "${item.amount.shown()} [${item.action?.title}]"
            is BudgetItem.Alert -> "! ${item.title} ${item.subtitle.orEmpty()}".trim() + item.button?.let { " [${it.title}]" }.orEmpty()
            is BudgetItem.Link -> item.title
            is BudgetItem.Sums -> (item.lines + item.total).joinToString("; ") { "${it.label} ${it.amount}" }
            is BudgetItem.Operation -> "${item.row.title} ${item.row.subtitle}"
            is BudgetItem.Hero -> "${item.label.orEmpty()} ${item.amount}".trim()
            is BudgetItem.Toggle -> item.title
            is BudgetItem.Buttons -> item.buttons.joinToString(" ") { "[${it.title}]" }
            is BudgetItem.Empty -> "${item.title} [${item.button?.title}]"
            else -> null
        }?.replace("\u2006\u2060", " ")?.replace('\u00A0', ' ')
    }

    @Test
    fun `WHEN month shown EXPECT a group as a row with its envelopes under it and a single one by itself`() {
        // Prepare
        val expected = listOf("1 000 ֏ [Распределить]", "Еда 540 ֏", "Кафе 40 ֏", "Книги 15 ֏", "Кот 50 ֏", "Новая категория", "Изменить категории")

        // Do
        val actual = monthItems(ordinary, december, quietOpen = false, emptySet(), month).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month shown EXPECT the group and its envelope in one card and the single ones in another`() {
        // Prepare
        val expected = listOf(
            Triple(EnvelopeKind.Group, true, false), Triple(EnvelopeKind.Child, false, true),
            Triple(EnvelopeKind.Plain, true, false), Triple(EnvelopeKind.Plain, false, true),
        )

        // Do
        val actual = monthItems(ordinary, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Envelope>()
            .map { Triple(it.kind, it.place.first, it.place.last) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a group is folded EXPECT its row alone`() {
        // Prepare
        val expected = listOf("Еда", "Книги", "Кот") to false

        // Do
        val rows = monthItems(ordinary, december, quietOpen = false, setOf(food), month).filterIsInstance<BudgetItem.Envelope>()
        val actual = rows.map { it.row.title } to rows.first().expanded

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the arrow of a group is pressed EXPECT it folded and nothing opened`() {
        // Prepare
        val expected = listOf("toggle") to emptyList<IosBudgetStep>()
        val group = monthItems(ordinary, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Envelope>().first()

        // Do
        group.onToggle()
        val actual = called.toList() to opened.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the link to the categories is pressed EXPECT them opened`() {
        // Prepare
        val expected = listOf("categories")
        val link = monthItems(ordinary, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Link>().last()

        // Do
        link.onClick()
        val actual = called.toList()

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
        val actual = monthItems(state, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Totals>().single().totals.toMap()["Потрачено"]

        // Check
        assertEquals(expected, actual?.replace("\u2006\u2060", " ")?.replace('\u00A0', ' '))
    }

    @Test
    fun `WHEN more is allocated than there is EXPECT the lack without a minus`() {
        // Prepare
        val expected = "\u2212700 ֏ [Уменьшить суммы]"

        // Do
        val actual = monthItems(month(-700), december, quietOpen = false, emptySet(), month).read().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one envelope is over EXPECT its plate to open it and the button the move`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80))
        val expected = listOf(IosBudgetStep.details(cat), IosBudgetStep.move(cat, MoveIntent.Cover))
        val plate = monthItems(state, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Alert>().first { it.key == "over" }

        // Do
        plate.onClick!!()
        plate.button!!.run()
        val actual = opened.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes are over EXPECT their sum and number in one plate`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80), envelope(books, 0, 5))
        val expected = "! Перерасход · 35 ֏ 2 конверта [Покрыть]"

        // Do
        val actual = monthItems(state, december, quietOpen = false, emptySet(), month).read()[1]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group covered an envelope EXPECT it said in the row and in both cards`() {
        // Prepare
        val state = month(
            0,
            envelope(food, 500, 0, BreakdownLine.CoveredChildLine(food, cafe, december, drams(-30))),
            envelope(cafe, 100, 130, BreakdownLine.CoveredFromGroupLine(cafe, food, december, drams(30))),
        )
        val expected = listOf("перерасход 30 ֏ покрыт родителем", "Покрыто родителем +30 ֏", "покрыл перерасход · 30 ֏")

        // Do
        val row = monthItems(state, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Envelope>()
            .single { it.row.title == "Кафе" }.row.note?.text.orEmpty()
        val covered = detailsItems(state, cafe, december, details).filterIsInstance<BudgetItem.Sums>().single().lines
            .single { it.label == "Покрыто родителем" }
        val gave = detailsItems(state, food, december, details).filterIsInstance<BudgetItem.Noted>().single().note.text
        val actual = listOf(row, "${covered.label} ${covered.amount}", gave).map { it.replace("\u2006\u2060", " ").replace('\u00A0', ' ') }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group opened EXPECT its sum with lines and actions and subcategories and operations`() {
        // Prepare
        val expected = listOf(
            "Группа 540 ֏",
            "Осталось с ноября 0 ֏; Распределено на группу +500 ֏; Распределено в подкатегории +100 ֏; Потрачено \u221260 ֏; Доступно 540 ֏",
            "Изменить сумму", "Взять из другого конверта", "Перевести в другой конверт",
            "# Подкатегории", "Кафе 40 ֏", "# 1 операция в декабре", "Кафе 1 дек",
        )

        // Do
        val actual = detailsItems(ordinary, food, december, details).read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory is not covered EXPECT the warning and covering first`() {
        // Prepare
        val state = month(1_000, envelope(food, 0, 0), envelope(cafe, 100, 130))
        val expected = listOf(
            "! Если не покрыть до конца декабря, 30 ֏ спишутся из Свободных января.", "[Покрыть из Свободных · 30]",
            "Взять из другого конверта", "Изменить сумму",
        )

        // Do
        val actual = detailsItems(state, food, december, details).read()
            .filter { it.startsWith("!") || it.startsWith("[") || it.startsWith("Взять") || it.startsWith("Изменить") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN covering from free money is pressed EXPECT the move from it`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80))
        val expected = listOf(IosBudgetStep.move(cat, MoveIntent.Cover, fromFree = true), IosBudgetStep.move(cat, MoveIntent.Take))

        // Do
        val items = detailsItems(state, cat, december, details)
        items.filterIsInstance<BudgetItem.Buttons>().single().buttons.single().run()
        items.filterIsInstance<BudgetItem.Link>().first().onClick()
        val actual = opened.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card lies over the amount EXPECT every action but the change of the amount`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80))
        val overAmount = DetailsActions(overAmount = true, opened::add, {}, { _, _ -> }, { _, _ -> })
        val expected = listOf(
            IosBudgetStep.move(cat, MoveIntent.Cover, fromFree = true),
            IosBudgetStep.move(cat, MoveIntent.Take),
        )

        // Do
        val items = detailsItems(state, cat, december, overAmount)
        items.filterIsInstance<BudgetItem.Buttons>().forEach { row -> row.buttons.forEach { it.run() } }
        items.filterIsInstance<BudgetItem.Link>().forEach { it.onClick() }
        val actual = opened.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another month is shown EXPECT no spending offered from it`() {
        // Prepare
        val expected = listOf("Подробнее", "Перевести")

        // Do
        val actual = monthItems(ordinary, january, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Envelope>().first { it.kind == EnvelopeKind.Child }.actions.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money opened EXPECT incomes shown even when there are none`() {
        // Prepare
        val expected = listOf("1 000 ֏", "Осталось с ноября +1 000 ֏; Доходы декабря 0 ֏; Свободно 1 000 ֏")

        // Do
        val actual = freeItems(ordinary) {}.read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes are over EXPECT a row of each covering it and one button for all`() {
        // Prepare
        val state = month(1_000, envelope(cat, 50, 80), envelope(books, 0, 5))
        var covered = false
        val expected = Triple(listOf("Кот \u221230 ֏", "Книги \u22125 ֏", "[Покрыть все · 35]"), IosBudgetStep.move(cat, MoveIntent.Cover), true)

        // Do
        val items = overspentItems(state, opened::add) { covered = true }
        items.filterIsInstance<BudgetItem.Envelope>().first().onClick()
        items.filterIsInstance<BudgetItem.Buttons>().single().buttons.single().run()
        val actual = Triple(items.read(), opened.single(), covered)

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
        val expected = listOf(listOf("Вернуть остаток в Свободные"), listOf("Вернуть остаток в Свободные"), emptyList())

        // Do
        val actual = listOf(december, november, january)
            .map { current -> detailsItems(state, old, current, details).filterIsInstance<BudgetItem.Link>().map { it.title } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has money EXPECT no move offered for it`() {
        // Prepare
        val state = month(1_000, envelope(old, 50, 10))
        val expected = listOf("Подробнее")

        // Do
        val actual = monthItems(state, december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Envelope>().single().actions.map { it.title }

        // Check
        assertEquals(expected, actual)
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
        val expected = listOf("\u221230 ֏", "Кот \u221230 ֏") to false

        // Do
        val row = monthItems(state, january, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Envelope>()
        val actual = (detailsItems(state, cat, january, details).read().take(1) + row.read()) to ("перерасход" in row.single().spoken)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the start EXPECT when the budget starts and no free money`() {
        // Prepare
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(BudgetMonth.BeforeStart(december, AMD, january, emptyList(), emptyList())), categories, emptyList(),
        ) as BudgetUiState.Ready
        val expected = listOf("Бюджет ведётся с января 2027") to 0

        // Do
        val items = monthItems(state, january, quietOpen = false, emptySet(), month)
        val actual = items.filterIsInstance<BudgetItem.Note>().map { it.text } to items.filterIsInstance<BudgetItem.Free>().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more is allocated than there is EXPECT the card called so`() {
        // Prepare
        val expected = "Распределено больше, чем есть" to "\u2212700\u00A0֏"

        // Do
        val free = monthItems(month(-700), december, quietOpen = false, emptySet(), month).filterIsInstance<BudgetItem.Free>().single()
        val actual = freeLabel(free.amount) to free.amount.shown()

        // Check
        assertEquals(expected, actual)
    }
}
