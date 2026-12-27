package app.moneta.core.designsystem.table

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.EditAction
import app.moneta.core.designsystem.component.keyBetween
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class CellInputTest {
    private val table = TypedTable()
    private val input = CellInput(table)

    private fun cell(row: Int, column: String = "sum") = MtCell(row, column)

    private fun type(vararg keys: Any) = keys.forEach {
        when (it) {
            is EarlyKey -> input.press(it)
            else -> it.toString().forEach { char -> input.press(EarlyKey.Text(char.toString())) }
        }
    }

    private val enter = EarlyKey.Enter(shift = false)
    private val left = EarlyKey.Edit(EditAction.Left)

    @Test
    fun `WHEN sixteen amounts come at once EXPECT each written to its own row in its turn`() {
        // Prepare
        val amounts = List(16) { 15_000 + it * 977 }
        input.open(cell(0))
        val expected = amounts.mapIndexed { row, amount -> "sum $row $amount" }

        // Do
        amounts.forEach { type(it, enter) }
        val actual = table.log.filter { it.startsWith("sum") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell is left EXPECT the write and the close of the first before the next is asked for`() {
        // Prepare
        input.open(cell(0))
        table.log.clear()
        val expected = listOf("sum 0 7", "close 0 Written 7", "edit 1")

        // Do
        table.logEdits = true
        type("7", enter)
        val actual = table.log.dropWhile { it == "edit 0" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row changes under an open cell EXPECT nothing written for an unchanged text`() {
        // Prepare
        input.open(cell(0))
        table.sums[0] = 999
        table.frame()
        val expected = listOf("close 0 Unchanged 100")

        // Do
        type(enter)
        val actual = table.log.take(1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old amount is typed again before the row shows the new one EXPECT it written`() {
        // Prepare
        input.open(cell(0))
        val expected = listOf("sum 0 7", "sum 0 100")

        // Do
        type("7", enter, EarlyKey.Enter(shift = true), "100", enter)
        val actual = table.log.filter { it.startsWith("sum") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell closes in any way EXPECT its outcome told once with the last text`() {
        // Prepare
        val ends = listOf<() -> Unit>(
            { type("7", enter) },
            { type(enter) },
            { type("7", EarlyKey.Escape) },
            { type("+", enter); input.open(cell(5)) },
            { type("7+"); input.end() },
            { type("7"); input.end() },
            { type("7"); table.gone += 0; input.drop() },
            { type("5"); input.press(EarlyKey.Text("500\n300")); input.end() },
            { type(EarlyKey.Undo) },
        )
        val expected = listOf(
            "Written 7", "Unchanged 100", "Cancelled 7", "NotWritten +", "NotWritten 7+", "Written 7", "NotWritten 7",
            "NotWritten 500\n300", "Unchanged 100",
        ).map { listOf("close 0 $it") }

        // Do
        val actual = ends.map { end ->
            table.reset()
            input.cancel()
            input.open(cell(0))
            table.log.clear()
            end()
            table.log.filter { it.startsWith("close 0") }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refused paste is followed by a digit EXPECT the refusal told and then taken back`() {
        // Prepare
        input.open(cell(0))
        val expected = listOf("refused 500\t300", "refused null", "sum 0 7", "close 0 Written 7")

        // Do
        input.press(EarlyKey.Text("500\t300"))
        type(enter, enter, "7", enter)
        val actual = table.log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z is pressed after typing EXPECT the text back and then the key passed on`() {
        // Prepare
        input.open(cell(0, "name"))
        val expected = listOf("до зарплаты" to true, "до " to true, "name 0" to true, null to false)

        // Do
        type("до зарплаты", EarlyKey.Backspace)
        val actual = List(4) { input.press(EarlyKey.Undo).let { taken -> input.open?.value?.text to taken } }

        // Check
        assertEquals<List<Pair<String?, Boolean>>>(expected, actual)
    }

    @Test
    fun `WHEN the field reports what was typed over the text of the closed cell EXPECT it in the open one`() {
        // Prepare
        input.open(cell(0))
        type("42", enter)
        val expected = "67"

        // Do
        input.hear(TextFieldValue("42", TextRange(2)), TextFieldValue("426", TextRange(3)))
        input.hear(TextFieldValue("426", TextRange(3)), TextFieldValue("4267", TextRange(4)))
        val actual = input.open?.value?.text

        // Check
        assertEquals(expected, actual)
    }

    /** On Android the keyboard may correct a word of the cell that Enter has just closed. */
    @Test
    fun `WHEN the word of the closed cell is corrected late EXPECT the open one left as it is`() {
        // Prepare
        input.open(cell(0, "name"))
        type("обд", enter)
        val expected = "name 1"

        // Do
        input.hear(TextFieldValue("обд", TextRange(3)), TextFieldValue("обед", TextRange(4)), late = true)
        input.hear(TextFieldValue("обд", TextRange(3)), TextFieldValue("об", TextRange(2)), late = true)
        input.hear(TextFieldValue("обд", TextRange(3)), TextFieldValue("обд", TextRange(1)), late = true)
        val actual = input.open?.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only character of a cell is typed over with the same one EXPECT the next one after it`() {
        // Prepare
        table.sums[0] = 1
        table.frame()
        input.open(cell(0))
        val expected = "15"

        // Do
        input.hear(TextFieldValue("1", TextRange(0, 1)), TextFieldValue("1", TextRange(1)))
        input.hear(TextFieldValue("1", TextRange(1)), TextFieldValue("15", TextRange(2)))
        val actual = input.open?.value?.text

        // Check
        assertEquals(expected, actual)
    }

    /** Compose drops the selection of a field as the focus leaves it. */
    @Test
    fun `WHEN the selection of a one digit amount is dropped and another amount has come EXPECT nothing written`() {
        // Prepare
        table.sums[0] = 5
        table.frame()
        input.open(cell(0))
        table.sums[0] = 200
        table.frame()
        val expected = listOf("close 0 Unchanged 5")

        // Do
        input.hear(TextFieldValue("5", TextRange(0, 1)), TextFieldValue("5", TextRange(1)))
        input.finish(CellMove.None)
        val actual = table.log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the word of the closed cell is finished late EXPECT nothing of it in the open one`() {
        // Prepare
        input.open(cell(0, "name"))
        type("обе", enter)
        val expected = "name 1"

        // Do
        listOf("обед", "обе ").forEach {
            input.hear(TextFieldValue("обе", TextRange(3), TextRange(0, 3)), TextFieldValue(it, TextRange(it.length)), late = true)
        }
        val actual = input.open?.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a write that asked for another cell fails EXPECT the next write to go on as usual`() {
        // Prepare
        input.open(cell(0))
        table.onWrite = {
            input.open(cell(5))
            error("no database")
        }
        val expected = cell(1)

        // Do
        runCatching { type("7", enter) }
        table.onWrite = {}
        type(enter)
        val actual = input.open?.cell

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another amount has come to the row and the old one is typed EXPECT it written`() {
        // Prepare
        input.open(cell(0))
        table.sums[0] = 200
        table.frame()
        val expected = listOf("sum 0 100", "close 0 Written 100")

        // Do
        type("100")
        input.finish(CellMove.None)
        val actual = table.log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the listener of a write finishes the cell itself EXPECT one write, one close and no next cell`() {
        // Prepare
        input.open(cell(0))
        table.onWrite = { input.end() }
        val expected = listOf("sum 0 7", "close 0 Written 7") to null

        // Do
        type("7", enter)
        val actual = table.log.toList() to input.open?.cell

        // Check
        assertEquals<Pair<List<String>, MtCell<Int>?>>(expected, actual)
    }

    @Test
    fun `WHEN the listener of a write opens another cell EXPECT it open after the close of the first`() {
        // Prepare
        input.open(cell(0))
        table.onWrite = { input.open(cell(5)) }
        val expected = listOf("sum 0 7", "close 0 Written 7") to cell(5)

        // Do
        type("7", enter)
        val actual = table.log.toList() to input.open?.cell

        // Check
        assertEquals<Pair<List<String>, MtCell<Int>?>>(expected, actual)
    }

    @Test
    fun `WHEN the listener of a close opens a cell while another is being opened EXPECT every one of them closed`() {
        // Prepare
        input.open(cell(0))
        var once = true
        table.onClose = { if (once) input.open(cell(5)).also { once = false } }
        val expected = listOf("close 0 Unchanged 100", "close 5 Unchanged 105") to cell(3)

        // Do
        input.open(cell(3))
        val actual = table.log.toList() to input.open?.cell

        // Check
        assertEquals<Pair<List<String>, MtCell<Int>?>>(expected, actual)
    }

    @Test
    fun `WHEN a write fails EXPECT the cell open and the next try written`() {
        // Prepare
        input.open(cell(0))
        table.onWrite = { error("no database") }
        val expected = Triple(true, "7", listOf("sum 0 7", "sum 0 7", "close 0 Written 7"))

        // Do
        val failed = runCatching { type("7", enter) }.isFailure
        val kept = input.open?.value?.text
        table.onWrite = {}
        type(enter)
        val actual = Triple(failed, kept, table.log.toList())

        // Check
        assertEquals<Triple<Boolean, String?, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN an input method composes in an untouched cell EXPECT its word kept whole`() {
        // Prepare
        input.open(cell(0, "name"))
        val before = input.open!!.value
        val composing = TextFieldValue("п", TextRange(1), TextRange(0, 1))

        // Do
        input.hear(before, composing)
        val actual = input.open?.value

        // Check
        assertEquals(composing, actual)
    }

    /** Whatever is typed, clicked, pasted or taken away: the same as [Person] with a sheet of paper would write. */
    @Test
    fun `WHEN events come in any order EXPECT what a person would write and no more`() {
        // Do
        repeat(20_000) { seed ->
            val random = Random(seed)
            val table = TypedTable()
            val input = CellInput(table)
            val person = Person()
            val field = Field(input)
            val events = List(random.nextInt(1, 60)) { randomEvent(random) }
            events.forEach { event ->
                if (event is TableEvent.Own) {
                    // First what it means: the model has not heard of it yet.
                    val meant = field.meaningOf(event)
                    field.perform(event)
                    if (meant != null) person.perform(meant)
                } else {
                    perform(event, table, input)
                    person.perform(event)
                }
                if (event == TableEvent.Frame) field.compose()
            }
            input.end()
            person.end()

            // Check
            assertEquals(person.log, table.log, "seed $seed: ${events.joinToString("\n")}\n")
            assertEquals(person.sums to person.names, table.sums to table.names, "seed $seed: $events")
        }
    }
}

private const val ROWS = 8

/** «7 text» — a key or a paste, the rest is by name. */
internal sealed interface TableEvent {
    data class Press(val key: EarlyKey) : TableEvent
    data class Open(val cell: MtCell<Int>, val typed: String) : TableEvent
    data class Row(val row: Int) : TableEvent
    data class Lock(val row: Int) : TableEvent
    data object Frame : TableEvent

    /** Alt or Cmd with an arrow: the field places the cursor itself. */
    data class Jump(val toEnd: Boolean) : TableEvent

    /** The field changes its text itself, as with an on-screen keyboard: whatever it holds by then. */
    sealed interface Own : TableEvent
    data class Types(val char: Char) : Own
    data object Erases : Own
    data class Corrects(val word: String) : Own
    data class Places(val at: Int) : Own
    data object Click : TableEvent
    data object Blur : TableEvent
    data object End : TableEvent
}

private val pastes = listOf("15000", "+50", "1\n2", "500\t300", "7\n", "\n", "a b")

private fun randomEvent(random: Random): TableEvent = when (random.nextInt(130)) {
    in 100..115 -> TableEvent.Types("0123456789+"[random.nextInt(11)])
    in 116..119 -> TableEvent.Erases
    in 120..122 -> TableEvent.Corrects(listOf("77", "5", "обед").random(random))
    in 123..125 -> TableEvent.Places(random.nextInt(6))
    in 126..129 -> TableEvent.Jump(random.nextBoolean())
    in 0..44 -> TableEvent.Press(EarlyKey.Text("0123456789+- "[random.nextInt(13)].toString()))
    in 45..52 -> TableEvent.Press(EarlyKey.Backspace)
    in 53..60 -> TableEvent.Press(EarlyKey.Edit(EditAction.entries.random(random), shift = false))
    in 61..63 -> TableEvent.Press(EarlyKey.Edit(listOf(EditAction.Left, EditAction.Right, EditAction.Home, EditAction.End).random(random), shift = true))
    in 64..74 -> TableEvent.Press(EarlyKey.Enter(random.nextInt(4) == 0))
    in 75..78 -> TableEvent.Press(EarlyKey.Tab(random.nextInt(3) == 0))
    in 79..80 -> TableEvent.Press(if (random.nextBoolean()) EarlyKey.Up else EarlyKey.Down)
    81 -> TableEvent.Press(EarlyKey.Escape)
    in 82..83 -> TableEvent.Press(EarlyKey.Undo)
    in 84..85 -> TableEvent.Press(EarlyKey.Text(pastes.random(random)))
    in 86..90 -> TableEvent.Open(MtCell(random.nextInt(ROWS), if (random.nextInt(3) == 0) "name" else "sum"), if (random.nextInt(3) == 0) "4" else "")
    in 91..95 -> TableEvent.Frame
    96 -> TableEvent.Click
    97 -> TableEvent.Blur
    98 -> if (random.nextBoolean()) TableEvent.End else TableEvent.Lock(random.nextInt(ROWS))
    else -> TableEvent.Row(random.nextInt(ROWS))
}

private fun perform(event: TableEvent, table: TypedTable, input: CellInput<Int>) {
    when (event) {
        is TableEvent.Press -> input.press(event.key)
        is TableEvent.Open -> input.open(event.cell, event.typed)
        is TableEvent.Row -> {
            table.gone = if (event.row in table.gone) table.gone - event.row else table.gone + event.row
            if (input.open?.cell?.key == event.row) input.drop()
        }
        is TableEvent.Lock -> {
            table.locked = if (event.row in table.locked) table.locked - event.row else table.locked + event.row
            if (input.open?.cell?.key == event.row) input.drop()
        }
        TableEvent.Frame -> table.frame()
        is TableEvent.Jump -> input.open?.let {
            input.touch()
            input.hear(it.value, it.value.copy(selection = TextRange(if (event.toEnd) it.value.text.length else 0)))
        }
        is TableEvent.Own -> Unit
        TableEvent.Click -> input.touch()
        TableEvent.Blur -> input.finish(CellMove.None)
        TableEvent.End -> input.end()
    }
}

/** The field over the cells: it learns the text of the open one with a frame only, and goes on from what it holds. */
private class Field(private val input: CellInput<Int>) {
    private var given = TextFieldValue()
    private var shown: MtCellEdit? = null

    fun compose() {
        val open = input.open ?: return
        given = open.value
        shown = open.edit
    }

    private fun after(event: TableEvent.Own): TextFieldValue {
        val from = given.selection.min
        val to = given.selection.max
        val text = given.text
        fun with(start: Int, what: String) = TextFieldValue(text.replaceRange(start, to, what), TextRange(start + what.length))
        return when (event) {
            is TableEvent.Types -> with(from, event.char.toString())
            TableEvent.Erases -> with(if (from == to) (from - 1).coerceAtLeast(0) else from, "")
            is TableEvent.Corrects -> with(0, event.word)
            is TableEvent.Places -> given.copy(selection = TextRange(event.at.coerceAtMost(text.length)))
        }
    }

    /** What the user has done by it; `null` — nothing, as the text it was for is gone, or nobody could tell. */
    fun meaningOf(event: TableEvent.Own): TableEvent? {
        val open = input.open ?: return null
        val late = shown !== open.edit
        if (isUnclear(event, open, late)) return null
        val changes = after(event).text != given.text
        return when (event) {
            is TableEvent.Types -> TableEvent.Press(EarlyKey.Text(event.char.toString()))
            TableEvent.Erases -> TableEvent.Press(EarlyKey.Backspace).takeIf { !late && changes }
            is TableEvent.Places -> event.takeUnless { late }
            is TableEvent.Corrects -> if (late) added(event).takeIf { changes } else event
        }
    }

    /** A correction that only adds characters at the cursor is typing. */
    private fun added(event: TableEvent.Own): TableEvent? {
        val head = given.text.take(given.selection.min)
        val tail = given.text.drop(given.selection.max)
        val text = after(event).text
        if (text.length <= head.length + tail.length || !text.startsWith(head) || !text.endsWith(tail)) return null
        // The word ends where the cursor is.
        return TableEvent.Press(EarlyKey.Text(text.substring(head.length, text.length - tail.length)))
    }

    /** The field has not caught up with the cell, and the event is not just a character more or less. */
    private fun isUnclear(event: TableEvent.Own, open: OpenCell<Int>, late: Boolean): Boolean {
        val inStep = given == open.value
        return when (event) {
            is TableEvent.Types -> !late && after(event).text == given.text
            TableEvent.Erases -> false
            is TableEvent.Places -> !late && !inStep || given.text.length == 1 && given.selection == TextRange(0, 1)
            is TableEvent.Corrects -> !late && (!inStep || !open.touched && given.selection.collapsed || keyBetween(given, after(event)) !is EarlyKey.Text)
        }
    }

    fun perform(event: TableEvent.Own) {
        val open = input.open ?: return
        val late = shown !== open.edit
        if (isUnclear(event, open, late)) return
        val before = given
        given = after(event)
        input.hear(before, given, late)
    }
}

private fun amount(text: String): Int? = if (Regex("[0-9]{1,6}([+-][0-9]{1,6})*").matches(text)) Regex("[+-]?[0-9]+").findAll(text).sumOf { it.value.toInt() } else null

/** Rows of a name and an amount. The rows shown lag behind the written until [frame]; «+5» adds to the written. */
private class TypedTable : CellTable<Int> {
    val log = mutableListOf<String>()
    var logEdits = false
    var onWrite: () -> Unit = {}
    var onClose: () -> Unit = {}
    var gone = emptySet<Int>()
    var locked = emptySet<Int>()
    val sums = MutableList(ROWS + 8) { 100 + it }
    val names = MutableList(ROWS + 8) { "name $it" }
    private var shownSums = sums.toList()
    private var shownNames = names.toList()

    fun frame() {
        shownSums = sums.toList()
        shownNames = names.toList()
    }

    fun reset() {
        gone = emptySet()
        sums.indices.forEach { sums[it] = 100 + it }
        frame()
    }

    override fun editOf(cell: MtCell<Int>): MtCellEdit? {
        val row = cell.key
        if (logEdits) log += "edit $row"
        if (row !in sums.indices || row in gone || row in locked) return null
        val sum = cell.column == "sum"
        return MtCellEdit(
            initial = if (sum) shownSums[row].toString() else shownNames[row],
            description = "",
            onCommit = { text ->
                if (sum) {
                    val value = if (text.startsWith("+")) amount(text.drop(1))?.let { sums[row] + it } else amount(text)
                    if (value != null) {
                        log += "sum $row $text"
                        sums[row] = value
                        onWrite()
                    }
                    value != null
                } else {
                    log += "name $row $text"
                    names[row] = text
                    true
                }
            },
            end = sum,
            arrowsMove = sum,
            onRefused = { log += "refused $it" },
            onClose = { outcome, text ->
                log += "close $row $outcome $text"
                onClose()
            },
        )
    }

    override fun next(from: MtCell<Int>, move: CellMove): MtCell<Int>? {
        val columns = listOf("name", "sum")
        val at = CellPosition(from.key, columns.indexOf(from.column))
        fun free(row: Int, column: Int) = column >= 0 && row !in gone && row !in locked
        val next = when (move) {
            CellMove.None -> null
            CellMove.Down -> nextEditable(at, 1, sums.size, listOf(at.column), ::free)
            CellMove.Up -> nextEditable(at, -1, sums.size, listOf(at.column), ::free)
            CellMove.Next -> nextEditable(at, 1, sums.size, listOf(0, 1), ::free)
            CellMove.Previous -> nextEditable(at, -1, sums.size, listOf(0, 1), ::free)
        }
        return next?.let { MtCell(it.row, columns[it.column]) }
    }
}

/**
 * The same by hand: one cell under the pencil, its text before and after the cursor. Shares nothing with the model but the
 * list of events.
 */
private class Person {
    val log = mutableListOf<String>()
    private val size = ROWS + 8
    val sums = MutableList(size) { 100 + it }
    val names = MutableList(size) { "name $it" }
    private var seenSums = sums.toList()
    private var seenNames = names.toList()
    private val gone = mutableSetOf<Int>()
    private val locked = mutableSetOf<Int>()

    private var row = -1
    private var sum = false
    private var first = ""
    private var text = ""
    private var from = 0
    private var to = 0
    private var virgin = true
    private var red = false
    private var refused: String? = null
    private val steps = mutableListOf<List<Any>>()
    private var kind = ' '

    /** Cell to the text its row showed when it was written. */
    private val stale = mutableMapOf<Pair<Int, Boolean>, String>()

    private fun closed(row: Int) = row !in 0 until size || row in gone || row in locked

    private fun start(newRow: Int, newSum: Boolean, typed: String = "") {
        if (closed(newRow)) return
        row = newRow
        sum = newSum
        first = if (sum) seenSums[row].toString() else seenNames[row]
        if (stale[row to sum] != first) stale.remove(row to sum)
        text = first
        from = 0
        to = first.length
        virgin = true
        red = false
        refused = null
        steps.clear()
        kind = ' '
        if (typed.isNotEmpty()) {
            write(typed)
        }
    }

    private fun shown() = if (sum) seenSums[row].toString() else seenNames[row]

    private fun changed() =
        refused != null || text != first || steps.isNotEmpty() && ((row to sum) in stale || !closed(row) && shown() != first)

    private fun step(next: Char) {
        if (kind != next) steps += listOf(text, from, to, virgin)
        kind = next
        if (refused != null) log += "refused null"
        refused = null
        red = false
        if (virgin) {
            from = 0
            to = text.length
        }
        virgin = false
    }

    private fun write(what: String) {
        step('t')
        val a = minOf(from, to)
        text = text.substring(0, a) + what + text.substring(maxOf(from, to))
        from = a + what.length
        to = from
        if (what == " ") kind = ' '
    }

    /** `true` — in the table; nothing to write counts as well. */
    private fun commit(): String? {
        if (refused != null) return null
        if (!changed()) return "Unchanged"
        if (sum) {
            val value = if (text.startsWith("+")) amount(text.drop(1))?.plus(sums[row]) else amount(text)
            if (value == null) {
                red = true
                return null
            }
            sums[row] = value
            log += "sum $row $text"
        } else {
            names[row] = text
            log += "name $row $text"
        }
        stale[row to sum] = first
        return "Written"
    }

    private fun stop(outcome: String) {
        log += "close $row $outcome ${refused ?: text}"
        row = -1
    }

    private fun move(rows: Int, cells: Int) {
        val order = (0 until size).flatMap { r -> listOf(r to false, r to true) }
        val here = order.indexOf(row to sum)
        val next = when {
            rows != 0 -> generateSequence(row + rows) { it + rows }.takeWhile { it in 0 until size }.firstOrNull { !closed(it) }?.let { it to sum }
            cells > 0 -> order.drop(here + 1).firstOrNull { !closed(it.first) }
            cells < 0 -> order.take(here).lastOrNull { !closed(it.first) }
            else -> null
        }
        val outcome = commit() ?: return
        stop(outcome)
        next?.let { start(it.first, it.second) }
    }

    fun end() {
        if (row < 0) return
        val outcome = if (red) null else commit()
        stop(outcome ?: "NotWritten")
    }

    fun perform(event: TableEvent) {
        when (event) {
            is TableEvent.Open -> {
                end()
                start(event.cell.key, event.cell.column == "sum", event.typed)
            }
            is TableEvent.Row -> toggle(gone, event.row)
            is TableEvent.Lock -> toggle(locked, event.row)
            TableEvent.Frame -> {
                seenSums = sums.toList()
                seenNames = names.toList()
            }
            TableEvent.Click -> if (row >= 0) virgin = false
            TableEvent.Blur -> if (row >= 0) move(0, 0)
            TableEvent.End -> end()
            is TableEvent.Press -> if (row >= 0) press(event.key)
            is TableEvent.Jump -> if (row >= 0) {
                virgin = false
                place(if (event.toEnd) text.length else 0)
            }
            is TableEvent.Places -> if (row >= 0) place(event.at.coerceAtMost(text.length))
            is TableEvent.Corrects -> if (row >= 0) correct(event.word)
            is TableEvent.Types, TableEvent.Erases -> error("said by its meaning")
        }
    }

    private fun place(at: Int) {
        from = at
        to = at
        kind = ' '
    }

    /** The word before the cursor, or all of an untouched text, becomes another one. */
    private fun correct(word: String) {
        val end = if (virgin) text.length else maxOf(from, to)
        step('t')
        text = word + text.substring(end)
        from = word.length
        to = from
    }

    private fun toggle(rows: MutableSet<Int>, which: Int) {
        if (!rows.add(which)) rows.remove(which)
        if (which == row) stop(if (changed()) "NotWritten" else "Unchanged")
    }

    private fun press(key: EarlyKey) {
        when (key) {
            is EarlyKey.Text -> paste(key.text)
            EarlyKey.Backspace -> {
                step('e')
                if (from == to) from = maxOf(0, from - 1)
                erase()
            }
            is EarlyKey.Enter -> move(if (key.shift) -1 else 1, 0)
            is EarlyKey.Tab -> move(0, if (key.shift) -1 else 1)
            EarlyKey.Up -> if (sum) move(-1, 0)
            EarlyKey.Down -> if (sum) move(1, 0)
            EarlyKey.Escape -> stop("Cancelled")
            EarlyKey.Undo -> back()
            is EarlyKey.Edit -> edit(key)
        }
    }

    private fun erase() {
        val a = minOf(from, to)
        text = text.substring(0, a) + text.substring(maxOf(from, to))
        from = a
        to = a
    }

    private fun paste(what: String) {
        val bare = what.trim('\n', '\t')
        when {
            bare.isEmpty() -> Unit
            sum && ('\n' in bare || '\t' in bare) -> {
                refused = bare
                red = true
                log += "refused $bare"
            }
            else -> write(bare.replace('\n', ' ').replace('\t', ' '))
        }
    }

    private fun back() {
        if (refused == null && text == first) return stop("Unchanged")
        if (refused != null) {
            log += "refused null"
            refused = null
        } else {
            val last = steps.removeLast()
            text = last[0] as String
            from = last[1] as Int
            to = last[2] as Int
        }
        virgin = text == first && from == 0 && to == text.length
        red = false
        kind = ' '
    }

    private fun wordBefore(place: Int): Int {
        var at = place
        while (at > 0 && !text[at - 1].isLetterOrDigit()) at--
        while (at > 0 && text[at - 1].isLetterOrDigit()) at--
        return at
    }

    private fun edit(key: EarlyKey.Edit) {
        val low = minOf(from, to)
        val high = maxOf(from, to)
        if (key.action == EditAction.EraseWord || key.action == EditAction.EraseToStart) {
            val start = if (low < high) low else if (key.action == EditAction.EraseWord) wordBefore(low) else 0
            if (start == high) {
                kind = ' '
                virgin = false
                return
            }
            val was = virgin
            virgin = false
            step('e')
            if (was && steps.last()[3] == false) steps[steps.lastIndex] = steps.last().dropLast(1) + true
            from = start
            to = high
            erase()
            return
        }
        if (key.action == EditAction.Delete) {
            if (low == high && high == text.length) {
                kind = ' '
                virgin = false
                return
            }
            // The selection is what it is here: Delete does not take an untouched text for typed over.
            val was = virgin
            virgin = false
            step('e')
            if (was && steps.last()[3] == false) steps[steps.lastIndex] = steps.last().dropLast(1) + true
            if (low == high) to = high + 1
            erase()
            return
        }
        kind = ' '
        virgin = false
        when (key.action) {
            EditAction.Left -> to = if (key.shift || low == high) maxOf(0, to - 1) else low
            EditAction.Right -> to = if (key.shift || low == high) minOf(text.length, to + 1) else high
            EditAction.Home -> to = 0
            EditAction.WordLeft -> to = wordBefore(to)
            EditAction.WordRight -> {
                while (to < text.length && !text[to].isLetterOrDigit()) to++
                while (to < text.length && text[to].isLetterOrDigit()) to++
            }
            EditAction.End -> to = text.length
            else -> {
                from = 0
                to = text.length
                return
            }
        }
        if (!key.shift) from = to
    }
}
