package app.moneta.feature.operations.table.card

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.table.TableScreen
import app.moneta.feature.operations.table.TableStand
import app.moneta.feature.operations.table.december
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val COMMENT = "Комментарий операции"

class OperationCardTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = TableStand()
    private lateinit var screen: TableScreen

    @AfterTest
    fun tearDown() {
        screen.close()
        stand.close()
    }

    private fun show(start: FeedDetail, width: Int = 1440) {
        screen = TableScreen(stand, width, start = start)
    }

    private fun seed(): Pair<OperationId, OperationId> = stand.run {
        val card = stand.account("Карта")
        stand.add(december(20), OperationDetails.Expense(card, 150_000, null, null), "first") to
            stand.add(december(19), OperationDetails.Expense(card, 250_000, null, null), "second")
    }

    private fun rule(day: Int): OccurrenceKey = stand.run {
        val card = stand.account("Карта")
        val id = stand.koin.get<RecurringOperationRepository>().create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 500_000, null, null), "аренда", RecurrenceRule(december(day), december(day), PeriodUnit.MONTH, 1), null,
            ),
        )
        OccurrenceKey(id, december(day))
    }

    private fun typeComment(text: String) {
        screen.click(screen.fieldBounds(COMMENT).center)
        screen.type(text)
    }

    @Test
    fun `WHEN another row is clicked with a typed comment EXPECT it written to the first operation`() {
        // Prepare
        val (first, second) = seed()
        show(FeedDetail.Operation(first))
        typeComment("typed")
        val expected = Triple("typed", "second", "second")

        // Do
        screen.click(screen.cell("second", "Счёт"))
        screen.frames()
        val actual = Triple(stand.stored(first)?.comment, stand.stored(second)?.comment, screen.field(COMMENT))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section is closed with a typed comment EXPECT it written`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        typeComment("typed")
        val expected = "typed"

        // Do
        screen.leave()
        val actual = stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed in the comment EXPECT the old text and the card open`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        typeComment("typed")
        val expected = "first" to "first"

        // Do
        screen.press(Key.Escape)
        val actual = screen.field(COMMENT) to stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changes the comment EXPECT the field to follow and nothing written back`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        val expected = Triple("theirs", "theirs", null)

        // Do
        stand.run {
            val before = checkNotNull(stand.stored(first))
            stand.operations.update(first, OperationInput(before.date, before.details, "theirs", before.tagIds))
        }
        screen.frames()
        val shown = screen.field(COMMENT)
        screen.press(Key.Escape)
        val actual = Triple(shown, stand.stored(first)?.comment, stand.undo.notice.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changes the comment under the typing EXPECT the typed text kept and written`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        typeComment("typed")
        val expected = "typed" to "typed"

        // Do
        stand.run {
            val before = checkNotNull(stand.stored(first))
            stand.operations.update(first, OperationInput(before.date, before.details, "theirs", before.tagIds))
        }
        screen.frames()
        val shown = screen.field(COMMENT)
        screen.press(Key.Enter)
        val actual = shown to stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is deleted elsewhere EXPECT the card closed`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        val expected = listOf(true, false)

        // Do
        val before = screen.has("Закрыть")
        stand.run { stand.operations.delete(first) }
        screen.frames()
        val actual = listOf(before, screen.has("Закрыть"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN post is pressed EXPECT the card of the created operation`() {
        // Prepare
        show(FeedDetail.Planned(rule(20)))
        val expected = Triple("аренда", 1, false)

        // Do
        screen.click("Провести")
        screen.frames()
        val actual = Triple(screen.field(COMMENT), stand.all().size, screen.has("Провести"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN post is undone EXPECT the card of the operation closed and the occurrence waiting again`() {
        // Prepare
        show(FeedDetail.Planned(rule(20)))
        screen.click("Провести")
        screen.frames()
        val expected = listOf(false, true)

        // Do
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = listOf(screen.has("Закрыть"), screen.row("аренда").orEmpty().contains("ждёт с 20 дек"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is skipped EXPECT the card closed`() {
        // Prepare
        show(FeedDetail.Planned(rule(20)))
        val expected = false to null

        // Do
        screen.click("Пропустить")
        screen.frames()
        val actual = screen.has("Закрыть") to screen.row("аренда")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date is picked EXPECT only the date changed`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        val before = checkNotNull(stand.stored(first))
        val expected = OperationInput(december(18), before.details, before.comment, before.tagIds)

        // Do
        screen.click(screen.bounds("20 декабря, вс").center)
        screen.click(screen.bounds(checkNotNull(screen.texts().firstOrNull { it.contains("18 декабря") || it == "18" })).center)
        screen.click("Готово")
        screen.frames()
        val actual = checkNotNull(stand.stored(first)).let { OperationInput(it.date, it.details, it.comment, it.tagIds) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tag is chosen in the card EXPECT it added to the others`() {
        // Prepare
        val (id, home, trip) = stand.run {
            val tags = stand.koin.get<TagRepository>()
            val home = tags.create(TagInput("дом", false))
            val trip = tags.create(TagInput("отпуск", false))
            Triple(stand.add(december(20), OperationDetails.Expense(stand.account("Карта"), 100, null, null), "first", setOf(home)), home, trip)
        }
        show(FeedDetail.Operation(id))
        val expected = setOf(home, trip)

        // Do
        screen.click(screen.bounds("Метки").center.copy(x = screen.fieldBounds(COMMENT).right - 4))
        screen.click("отпуск")
        screen.frames()
        val actual = stand.stored(id)?.tagIds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a reconciled date is clicked EXPECT the form`() {
        // Prepare
        val (first, _) = seed()
        stand.run { stand.operations.markReconciled(setOf(first)) }
        show(FeedDetail.Operation(first))
        val expected = listOf(true, true)

        // Do
        val marked = screen.has("Сверена с выпиской")
        screen.click("20 декабря, вс")
        screen.frames()
        val actual = listOf(marked, screen.has("Изменить операцию"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment is asked for on a window without its column EXPECT the field of the card focused`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.New, 1280)
        screen.press(Key.Escape)
        screen.longPress(screen.cell("first", "Счёт"))
        val expected = "typed"

        // Do
        screen.click("Изменить комментарий")
        screen.frames()
        screen.type("typed")
        screen.press(Key.Enter)
        val actual = stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window narrows to a phone with a typed comment EXPECT it written`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        typeComment("typed")
        val expected = "typed"

        // Do
        screen.resize(600)
        val actual = stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changes the comment under the typing and Esc is pressed EXPECT their comment shown`() {
        // Prepare
        val (first, _) = seed()
        show(FeedDetail.Operation(first))
        typeComment("typed")
        stand.run {
            val before = checkNotNull(stand.stored(first))
            stand.operations.update(first, OperationInput(before.date, before.details, "theirs", before.tagIds))
        }
        screen.frames()
        val expected = "theirs" to "theirs"

        // Do
        screen.press(Key.Escape)
        val actual = screen.field(COMMENT) to stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment was not written EXPECT Esc to bring back the saved one`() {
        // Prepare
        val (first, _) = seed()
        stand.failWrites = true
        show(FeedDetail.Operation(first))
        typeComment("typed")
        screen.press(Key.Enter)
        val expected = listOf("typed", "first", "first")

        // Do
        val kept = screen.field(COMMENT)
        screen.click(screen.fieldBounds(COMMENT).center)
        screen.press(Key.Escape)
        val actual = listOf(kept, screen.field(COMMENT), stand.stored(first)?.comment)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment was not written EXPECT the next try to write it`() {
        // Prepare
        val (first, _) = seed()
        stand.failWrites = true
        show(FeedDetail.Operation(first))
        typeComment("typed")
        screen.press(Key.Enter)
        stand.failWrites = false
        val expected = "typed"

        // Do
        screen.click(screen.fieldBounds(COMMENT).center)
        screen.press(Key.Enter)
        val actual = stand.stored(first)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is saved and undone EXPECT the operation as it was before`() {
        // Prepare
        val (first, _) = seed()
        stand.run { stand.operations.markReconciled(setOf(first)) }
        val before = checkNotNull(stand.stored(first))
        show(FeedDetail.Edit(first))
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        screen.frames()
        val expected = listOf(true, false, before)

        // Do
        val saved = checkNotNull(stand.stored(first))
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = listOf(saved.details != before.details, saved.reconciled, stand.stored(first)?.copy(meta = before.meta))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation is saved from the form and undone EXPECT it gone`() {
        // Prepare
        seed()
        show(FeedDetail.New)
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        screen.frames()
        val expected = 3 to 2

        // Do
        val saved = stand.all().size
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = saved to stand.all().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form of a debt is saved and undone EXPECT the debt as it was before`() {
        // Prepare
        val id = stand.run {
            val card = stand.account("Карта")
            stand.add(december(20), OperationDetails.Debt(card, 150_000, DebtDirection.GIVEN, stand.payee("Аня"), null), "долг")
        }
        val before = checkNotNull(stand.stored(id))
        show(FeedDetail.Edit(id))
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        screen.frames()
        val expected = true to before.details

        // Do
        val changed = stand.stored(id)?.details != before.details
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = changed to stand.stored(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN writing from the form fails EXPECT no step, and the next try to save`() {
        // Prepare
        val (first, _) = seed()
        stand.failWrites = true
        show(FeedDetail.Edit(first))
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        screen.frames()
        val before = 150_000L
        val expected = listOf(true, null, true, true)

        // Do
        val open = screen.has("Изменить операцию")
        val step = stand.undo.notice.value
        stand.failWrites = false
        screen.press(Key.Enter)
        screen.frames()
        val saved = (stand.stored(first)?.details as OperationDetails.Expense).amountMinor != before
        val actual = listOf(open, step, saved, stand.undo.notice.value?.canUndo)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is deleted from its form EXPECT the step at once, without the snackbar of the shell`() {
        // Prepare
        val (first, second) = seed()
        show(FeedDetail.Edit(first))
        val ofShell = mutableListOf<OperationId>()
        val watching = CoroutineScope(Dispatchers.Unconfined).launch {
            stand.koin.get<OperationDeletion>().pending.collect { if (it != null) ofShell += it }
        }
        val expected = listOf(listOf(second), emptyList(), setOf(first, second))

        // Do
        screen.click("Удалить операцию")
        screen.frames()
        watching.cancel()
        val left = stand.all().map { it.id }
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = listOf(left, ofShell, stand.all().mapTo(mutableSetOf()) { it.id })

        // Check
        assertEquals(expected, actual)
    }
}
