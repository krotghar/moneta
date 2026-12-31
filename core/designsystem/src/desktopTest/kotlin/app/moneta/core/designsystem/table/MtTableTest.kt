package app.moneta.core.designsystem.table

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.NativeClipboard
import java.awt.datatransfer.StringSelection
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import kotlin.random.Random
import androidx.compose.ui.input.key.utf16CodePoint
import kotlinx.datetime.LocalDate
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.RuDatePickerDialog
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.BasicTextField
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.FakeElement
import app.moneta.core.designsystem.component.FakePage
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.PageKey
import app.moneta.core.designsystem.component.composeKeyOf
import app.moneta.core.designsystem.component.keyPage
import app.moneta.core.designsystem.component.mtLayerOpening
import app.moneta.core.designsystem.component.platformKeyPage
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TABLE_HEIGHT = 300

private data class Item(val id: String, val name: String, val sum: String, val group: Boolean = false, val closed: Boolean = false)

@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class MtTableTest {
    @get:Rule
    val swing = SwingThreadRule()

    private var rows by mutableStateOf(List(30) { Item("r$it", "name $it", "$it", group = it == 2) })
    private var withSum by mutableStateOf(true)
    private val hits = mutableListOf<String>()
    private val currents = mutableListOf<String>()
    private val writes = mutableListOf<String>()
    private val keys = mutableListOf<Key>()
    private var accepts = true
    private var onWrite: () -> Unit = {}
    private var shown by mutableStateOf(true)
    private var onState: (MtTableState<String>) -> Unit = {}
    /** `null` — the state is made without the parameter. */
    private var marks: Set<String>? = null
    /** Another one makes the state anew, as after a return to the section. */
    private var visit by mutableStateOf(0)
    private var failOnClose = false
    private var tableHeight by mutableStateOf(TABLE_HEIGHT)
    private var arrows = false
    /** «column row» of the cells that cannot be edited. */
    private var locked by mutableStateOf(emptySet<String>())
    private var apple = false
    private val cancels = mutableListOf<String>()
    private val closes = mutableListOf<String>()
    private val refusals = mutableListOf<String?>()
    /** Under a root of the shell's keyboard, whose handler keeps what reaches it in [passed]. */
    private var rooted = false
    private val passed = mutableListOf<MtShortcut>()
    private var onPassed: () -> Unit = {}
    private val texts = mutableListOf<String>()
    /** Draws a third, narrow `end` column when set. */
    private var parts: (MtCellScope.() -> Unit)? = null
    private lateinit var table: MtTableState<String>
    private lateinit var focus: FocusManager
    private val outside = FocusRequester()
    private var outsideFocused = false
    private var scene: ImageComposeScene? = null
    private val dispatcher = StandardTestDispatcher()
    private var time = 0L

    /** A clipboard of the test, not of the machine. */
    private var copied = ""
    @OptIn(ExperimentalComposeUiApi::class)
    private val clipboard = object : Clipboard {
        override val nativeClipboard: NativeClipboard get() = error("not for tests")
        override suspend fun getClipEntry(): ClipEntry = ClipEntry(StringSelection(copied))
        override suspend fun setClipEntry(clipEntry: ClipEntry?) = Unit
    }

    /** The paste of the field itself, as on Android and the desktop. */
    private fun pasteInto(description: String, text: String) {
        copied = text
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(description) }
        val before = table.field.turn
        field.config[SemanticsActions.PasteText].action!!.invoke()
        // The field reads the clipboard on another thread.
        repeat(200) {
            frames()
            if (table.field.turn != before) return
            Thread.sleep(5)
        }
    }

    private fun show(): ImageComposeScene {
        val scene = ImageComposeScene(600, TABLE_HEIGHT + 60, Density(1f), dispatcher) {
            CompositionLocalProvider(LocalApplePlatform provides apple, LocalTouchInput provides false, LocalClipboard provides clipboard) {
                MonetaTheme { Root {
                    focus = LocalFocusManager.current
                    table = key(visit) { marks?.let { rememberMtTableState(it) } ?: rememberMtTableState() }
                    remember(table) { onState(table) }
                    val columns = listOfNotNull(
                        mtCheckColumn<Item>(MonetaTheme.colors.primary),
                        MtTableColumn<Item>("name", "Название", 200.dp, edit = { item ->
                            MtCellEdit(item.name, "Название", { write("name", item, it) })
                        }, below = { _, text -> LaunchedEffect(text) { texts += text } }, editable = { !it.closed && "name ${it.id}" !in locked }) { text(it.name) },
                        if (withSum) {
                            MtTableColumn<Item>("sum", "Сумма", 100.dp, end = true, sortable = true, hint = { "hint ${it.id}" }, edit = { item ->
                                MtCellEdit(
                                    item.sum, "Сумма", { write("sum", item, it) }, end = true, arrowsMove = arrows,
                                    onRefused = { refusals += it },
                                    onClose = { outcome, text ->
                                        if (outcome == MtCellOutcome.Cancelled) cancels += item.id
                                        closes += "${item.id} $outcome $text"
                                        if (failOnClose) error("the listener failed")
                                    },
                                )
                            }, editable = { !it.closed && "sum ${it.id}" !in locked }) { text("${it.sum} ֏") }
                        } else {
                            null
                        },
                        parts?.let { draw -> MtTableColumn<Item>("parts", "Части", 120.dp, end = true) { draw() } },
                    )
                    Column {
                    if (shown) MtTable(
                        rows, { it.id }, columns, table, { it.name },
                        modifier = Modifier.height(tableHeight.dp).onPreviewKeyEvent(::before),
                        kind = { if (it.group) MtRowKind.Group else MtRowKind.Row },
                        onCurrent = { currents += it },
                        onHit = { hits += "${it.gesture} ${it.key} ${it.column}" },
                        onKey = { event ->
                            if (event.type == KeyEventType.KeyDown) keys += event.key
                            typing && startEdit(event)
                        },
                        onPreviewKey = ::before,
                    )
                    Box(Modifier.size(40.dp).onFocusChanged { outsideFocused = it.isFocused }.focusRequester(outside).focusable())
                    if (dialog) RuDatePickerDialog(LocalDate(2026, 12, 26), {}, { dialog = false })
                    if (names) MtAnchoredMenu(
                        Rect(10f, 10f, 100f, 40f),
                        listOf("Еда", "Книги", "Спорт").map { name -> MtMenuEntry.Item(name) { writes += "$name ${table.current}" } },
                        { names = false }, searchHint = "Категория",
                    )
                    if (menu) MtAnchoredMenu(Rect(10f, 10f, 100f, 40f), listOf(MtMenuEntry.Item("Карта") { chosen++ }), { menu = false })
                    if (rooted) BasicTextField("", {}, Modifier.size(40.dp).focusRequester(plain))
                    }
                } }
            }
        }
        this.scene = scene
        frames()
        return scene
    }

    private val plain = FocusRequester()
    private var dialog by mutableStateOf(false)
    private var menu by mutableStateOf(false)
    private var names by mutableStateOf(false)
    private var chosen = 0

    @Composable
    private fun Root(content: @Composable () -> Unit) {
        if (!rooted) return content()
        MtShortcutRoot {
            MtShortcuts {
                passed += it
                onPassed()
                true
            }
            content()
        }
    }

    @AfterTest
    fun close() {
        scene?.close()
        keyPage = platformKeyPage()
    }

    /** The keys come from a page, as in a browser. */
    private fun paged(): FakePage = FakePage().also { page ->
        keyPage = page
        page.event = { key ->
            KeyEvent(
                composeKeyOf(if (key.code.isEmpty() && key.key.length == 1 && key.key[0].isDigit()) key.copy(code = "Digit${key.key}") else key),
                if (key.down) KeyEventType.KeyDown else KeyEventType.KeyUp,
                codePoint = if (key.key.length == 1) key.key[0].code else 0,
                isCtrlPressed = key.ctrl, isMetaPressed = key.meta, isAltPressed = key.alt, isShiftPressed = key.shift,
            )
        }
        page.toCompose = { scene!!.sendKeyEvent(page.event(it)) }
    }

    /** As in «Бюджет»: the caller hears every key first, through the focus or from the page. */
    private val before = mutableListOf<String>()
    private var held: Key? = null

    private fun before(event: KeyEvent): Boolean {
        before += "${event.key} ${event.type}"
        return event.key == held
    }

    /** As in «Бюджет»: Enter opens the current cell, a digit opens it with that digit. */
    private var typing = false

    private fun startEdit(event: KeyEvent): Boolean {
        val row = table.current ?: return false
        if (event.type == KeyEventType.KeyDown && event.key == Key.C) {
            mtLayerOpening()
            names = true
            return true
        }
        val digit = event.utf16CodePoint.toChar().takeIf { it.isDigit() }
        if (event.type != KeyEventType.KeyDown || digit == null && event.key != Key.Enter) return false
        table.edit(row, "sum", digit?.toString().orEmpty())
        return true
    }

    /** The input of a closed field has left the page, and the keys kept meanwhile are pressed again. */
    private fun FakePage.settle() {
        active = null
        frame()
    }

    /** A page over the table of the scene, with the shell around it: what nobody on the page takes Compose hears of. */
    private fun pagedTable(row: String): FakePage {
        val page = paged()
        typing = true
        arrows = true
        rooted = true
        show()
        edit(row, "sum")
        page.enterField()
        return page
    }

    private val bracket = PageKey("]", "BracketRight")
    private val undoOnPage = PageKey("z", "KeyZ", ctrl = true)

    @Test
    fun `WHEN an arrow and a digit follow Esc with no frame EXPECT the digit in the row above`() {
        // Prepare
        val page = pagedTable("r4")
        val expected = Triple(emptyList<String>(), MtCell("r3", "sum"), "7")

        // Do
        page.press("Escape", "ArrowUp", "7")
        page.settle()
        frames()
        val actual = Triple(writes.toList(), table.editing, fieldText())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN keys come from a page Compose hears too EXPECT the caller to hear each of them before the table once`() {
        // Prepare
        val page = pagedTable("r4")
        page.press("Escape")
        page.isHeard = true
        held = Key.K
        frames()
        val pressed = listOf(
            PageKey("Delete", "Delete"), PageKey("Delete", "Delete", down = false), PageKey("ArrowUp", "ArrowUp"), PageKey("k", "KeyK"),
            bracket, PageKey("Escape", "Escape"), PageKey("Enter", "Enter"),
        )
        val expected = pressed.map { page.event(it).run { "$key $type" } } to listOf(MtShortcut(Key.Delete), MtShortcut(Key.RightBracket))
        before.clear()

        // Do
        pressed.forEach { page.press(it) }
        frames()
        val actual = before.toList() to passed.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the shell opens a search over an open cell EXPECT the text in the search and the amount still there`() {
        // Prepare
        val page = pagedTable("r4")
        onPassed = {
            if (passed.last().key == Key.K) {
                mtLayerOpening()
                names = true
            }
        }
        val quickJump = PageKey("k", "KeyK", ctrl = true)
        val expected = Triple(listOf("Книги r4", "sum r4 12", "sum r5 7"), 1, false)

        // Do
        page.press("1", "2")
        page.press(quickJump)
        page.write("Кни")
        page.press(quickJump)
        frames()
        page.write("ги")
        repeat(4) { page.settle() }
        frames()
        page.press("Enter", "ArrowDown", "7", "Enter")
        repeat(4) { page.settle() }
        frames()
        val actual = Triple(writes.toList(), passed.count { it.key == Key.K }, names)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc and an arrow come while a dialog is over the table EXPECT the marks and the current row as they were`() {
        // Prepare
        val page = pagedTable("r4")
        page.press("Escape", " ")
        dialog = true
        frames()
        val expected = setOf("r4") to "r4"

        // Do
        page.press("ArrowDown", "Escape")
        frames()
        val actual = table.marked to table.current

        // Check
        assertEquals<Pair<Set<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN keys go on through several closed cells with no frame EXPECT every one in its turn`() {
        // Prepare
        val page = pagedTable("r4")
        val expected = Triple(listOf("sum r3 7", "sum r4 8"), listOf(MtShortcut(Key.RightBracket)), MtCell("r3", "sum"))

        // Do
        page.press("Escape", "ArrowUp", "7", "ArrowDown", "8", "Enter", "Escape", "ArrowUp")
        page.press(bracket)
        page.press("ArrowUp", "Enter")
        repeat(4) { page.settle() }
        frames()
        val actual = Triple(writes.toList(), passed.toList(), table.editing)

        // Check
        assertEquals<Triple<List<String>, List<MtShortcut>, MtCell<String>?>>(expected, actual)
    }

    @Test
    fun `WHEN an arrow and a digit follow Enter in the last row EXPECT the digit in the row above`() {
        // Prepare
        rows = rows.take(3)
        val page = pagedTable("r2")
        val expected = Triple(listOf("sum r2 42"), MtCell("r1", "sum"), "5")

        // Do
        page.press("4", "2", "Enter", "ArrowUp", "5")
        page.settle()
        frames()
        val actual = Triple(writes.toList(), table.editing, fieldText())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN a key of the section follows Esc with no frame EXPECT it told once and before the digit`() {
        // Prepare
        val page = pagedTable("r1")
        val order = mutableListOf<String>()
        onPassed = { order += "passed ${table.editing}" }
        val expected = Triple(listOf("passed null"), listOf(MtShortcut(Key.RightBracket)), MtCell("r1", "sum"))

        // Do
        page.press("Escape")
        page.press(bracket)
        page.press("7")
        page.settle()
        frames()
        val actual = Triple(order.toList(), passed.toList(), table.editing)

        // Check
        assertEquals<Triple<List<String>, List<MtShortcut>, MtCell<String>?>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z is pressed twice after Enter with no frame EXPECT both passed on`() {
        // Prepare
        val page = pagedTable("r0")
        val expected = Triple(listOf("sum r0 7"), listOf(undo, undo), null)

        // Do
        page.press("7", "Enter")
        page.press(undoOnPage)
        page.press(undoOnPage)
        page.settle()
        frames()
        val actual = Triple(writes.toList(), passed.toList(), table.editing)

        // Check
        assertEquals<Triple<List<String>, List<MtShortcut>, MtCell<String>?>>(expected, actual)
    }

    @Test
    fun `WHEN a digit follows Ctrl+Z in an untouched cell with no frame EXPECT it in that cell`() {
        // Prepare
        val page = pagedTable("r1")
        val expected = Triple(listOf(undo), MtCell("r1", "sum"), "7")

        // Do
        page.press(undoOnPage)
        page.press("7")
        page.settle()
        frames()
        val actual = Triple(passed.toList(), table.editing, fieldText())

        // Check
        assertEquals<Triple<List<MtShortcut>, MtCell<String>?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the cell closes for another field EXPECT the keys after it left to that field`() {
        // Prepare
        val page = pagedTable("r1")
        val expected = Triple(listOf("sum r1 7"), false, null)

        // Do
        page.press("7")
        plain.requestFocus()
        val taken = page.press(PageKey("5"))
        val actual = Triple(writes.toList(), taken, table.editing)

        // Check
        assertEquals<Triple<List<String>, Boolean, MtCell<String>?>>(expected, actual)
    }

    /** Whatever closes a cell and however early: with [settled] frames before that. */
    private fun rowTypedInAfter(settled: Int, close: () -> Unit): Pair<MtCell<String>?, String?> {
        rows = List(6) { Item("r$it", "name", "10$it") }
        table.closeEditor()
        frames()
        table.focus()
        table.edit("r3", "sum")
        repeat(settled) { frame() }
        close()
        repeat(4) { frames() }
        press(Key.DirectionUp)
        send(Key.Seven, '7'.code)
        frames()
        return table.editing to fieldText()
    }

    @Test
    fun `WHEN a cell closes in any way and at any moment EXPECT the table to hear the keys after it`() {
        // Prepare
        typing = true
        rooted = true
        show()
        click(at(0))
        val ways = listOf<() -> Unit>(
            { send(Key.Escape) },
            { table.closeEditor() },
            { table.finishEditor() },
            { sendUndo() },
            { rows = rows.map { if (it.id == "r3") it.copy(closed = true) else it } },
        )
        val expected = ways.map { List(4) { MtCell("r2", "sum") to "7" } }

        // Do
        val actual = ways.map { way -> List(4) { settled -> rowTypedInAfter(settled, way) } }

        // Check
        assertEquals<List<List<Pair<MtCell<String>?, String?>>>>(expected, actual)
    }

    @Test
    fun `WHEN a cell closes before its field got the focus and another field takes it EXPECT the focus left there`() {
        // Prepare
        rooted = true
        show()
        click(at(0))
        val expected = List(4) { true }

        // Do
        val actual = List(4) { settled ->
            table.focus()
            table.edit("r3", "sum")
            repeat(settled) { frame() }
            table.closeEditor()
            outside.requestFocus()
            repeat(4) { frames() }
            outsideFocused
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit nobody takes follows Esc with no frame EXPECT the shell not to hear it`() {
        // Prepare
        val page = pagedTable("r1")
        typing = false
        val expected = listOf(MtShortcut(Key.RightBracket))

        // Do
        page.press("Escape", "3")
        page.press(bracket)
        page.settle()
        frames()
        val actual = passed.toList()

        // Check
        assertEquals<List<MtShortcut>>(expected, actual)
    }

    @Test
    fun `WHEN a refused amount is open and the focus is nobody's EXPECT the keys still for the cell`() {
        // Prepare
        val page = pagedTable("r1")
        typing = false
        accepts = false
        page.press("4", "Enter")
        frames()
        focus.clearFocus(force = true)
        frames()
        writes.clear()
        accepts = true
        val expected = Triple(listOf("sum r1 42"), MtCell("r2", "sum"), emptyList<MtShortcut>())

        // Do
        page.press("2", "Enter")
        frames()
        val actual = Triple(writes.toList(), table.editing, passed.toList())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    /** The digits of [passed], which open the sections of the shell. */
    private fun sections(): List<Key> = passed.map { it.key }.filter { it == Key.Five || it == Key.Two || it == Key.Zero }

    @Test
    fun `WHEN an amount is typed on after Esc, slowly EXPECT no section opened by any of its digits`() {
        // Prepare
        val page = pagedTable("r1")
        typing = false
        val expected = emptyList<Key>()

        // Do
        page.press("Escape")
        page.write("500")
        repeat(2) {
            page.now += 900
            page.write("0")
        }
        val actual = sections()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit comes a second after the cell has closed EXPECT the section opened`() {
        // Prepare
        val page = pagedTable("r1")
        typing = false
        page.press("Escape", "5")
        page.now += 1000
        val expected = listOf(Key.Two)

        // Do
        page.press("2")
        val actual = sections()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is chosen and no cell has been open EXPECT a digit to open the section at once`() {
        // Prepare
        val page = paged()
        rooted = true
        show()
        click(at(3))
        page.press("ArrowDown")
        val expected = Triple(listOf(Key.Two), "r4", null)

        // Do
        page.press("2")
        val actual = Triple(sections(), table.current, table.editing)

        // Check
        assertEquals<Triple<List<Key>, String?, MtCell<String>?>>(expected, actual)
    }

    private val letterC = PageKey("c", "KeyC")

    private fun FakePage.write(text: String) = text.forEach { press(PageKey(it.toString())) }

    /** The runs of the live stand that lost a key or put an amount into another row. */
    @Test
    fun `WHEN keys come while nobody has the focus of the page EXPECT every one where it was meant`() {
        // Prepare
        rows = List(8) { Item("r$it", "name", "10$it") }
        val page = pagedTable("r2")
        val runs = listOf<() -> Unit>(
            // «4», Enter, «89192», Esc, up, «7», down: the up was lost.
            { page.write("4"); page.press("Enter"); page.write("89192"); page.press("Escape", "ArrowUp", "7", "ArrowDown") },
            // Esc, up, Enter, an amount: the cell did not open.
            { page.press("Escape", "ArrowUp", "Enter"); page.write("58"); page.press("Enter") },
            // Esc, a letter of nobody's, an amount, Enter: nothing was written.
            { page.press("Escape"); page.write("ъ7107"); page.press("Enter") },
            // Two undone at once.
            { page.write("61"); page.press("Enter"); page.write("62"); page.press("Enter"); page.press(undoOnPage); page.press(undoOnPage) },
            // The category of one row and of the next.
            { page.press("Escape"); page.press(letterC); page.write("Книги"); frames(); page.press("Enter", "ArrowDown"); page.press(letterC); page.write("Спорт"); frames(); page.press("Enter") },
        )
        val expected = listOf(
            listOf("sum r2 4", "sum r2 7") to 0, listOf("sum r1 58") to 0, listOf("sum r2 7107") to 0,
            listOf("sum r2 61", "sum r3 62") to 2, listOf("Книги r2", "Спорт r3") to 0,
        )

        // Do
        val actual = runs.map { run ->
            page.press("Escape", "Escape")
            table.edit("r2", "sum")
            frames()
            writes.clear()
            passed.clear()
            run()
            repeat(4) { page.settle() }
            frames()
            writes.toList() to passed.count { it == undo }
        }

        // Check
        assertEquals(expected, actual)
    }

    /**
     * Everything a person does in the table, in any order and with a frame anywhere, while the page loses its focus or
     * gives it back at random: the same as [Sheet] says.
     */
    @Test
    fun `WHEN edits, moves, undo, menus and the search come in any order EXPECT everything where a person sees it`() {
        // Prepare
        rows = List(6) { Item("r$it", "name", "10$it") }
        val page = pagedTable("r2")

        // Do
        repeat(400) { seed ->
            val random = Random(seed)
            repeat(3) { page.press("Escape") }
            frames()
            table.focus()
            table.select("r2")
            frames()
            writes.clear()
            passed.clear()
            val sheet = Sheet(row = 2, size = 6)
            val done = mutableListOf<String>()
            repeat(random.nextInt(4, 24)) {
                val step = sheet.next(random)
                done += step
                when {
                    step.startsWith("menu ") -> {
                        page.press(letterC)
                        if (random.nextBoolean()) frames()
                        page.write(step.substringAfterLast(' '))
                        if (random.nextBoolean()) frame()
                        page.press("Enter")
                        // The choice is made in the menu, and that has to come first.
                        if (names) frames()
                    }
                    step == "search" -> {
                        // No menu is still leaving under the pointer.
                        frames()
                        click(plainAt())
                        page.press("7", "Enter")
                        table.focus()
                    }
                    step == "]" -> page.press(bracket)
                    step == "undo" -> page.press(undoOnPage)
                    else -> page.press(step)
                }
                page.isHeard = random.nextInt(4) == 0
                page.active = if (random.nextBoolean()) null else FakeElement("10${random.nextInt(6)}", TextRange(0, 3))
                if (random.nextInt(3) == 0) {
                    page.frame()
                    frame()
                }
            }
            repeat(12) { page.frame() }
            frames()

            // Check
            assertEquals(sheet.log, writes.toList(), "seed $seed: $done")
            assertEquals(sheet.undone to sheet.months, passed.count { it == undo } to passed.count { it.key == Key.RightBracket }, "seed $seed: $done")
        }
    }

    /** The table as a person has it in mind: Down and Up write and move with a cell open, and only move without one. */
    private class Sheet(private var row: Int, private val size: Int) {
        val log = mutableListOf<String>()
        var undone = 0
        var months = 0
        private var text: String? = null

        fun next(random: Random): String {
            val cell = listOf("Enter", "Escape", "ArrowUp", "ArrowDown", "undo", "1", "2", "3", "7")
            val free = cell - "Escape" + listOf("]", "search", "menu Книги", "menu Спорт")
            return (if (text == null) free else cell).random(random).also(::take)
        }

        private fun take(step: String) {
            val typed = text
            when {
                step.startsWith("menu ") -> log += "${step.substringAfter(' ')} r$row"
                step == "search" -> Unit
                step == "]" -> months++
                step == "Escape" -> text = null
                step == "undo" -> if (typed.isNullOrEmpty()) {
                    text = null
                    undone++
                } else {
                    text = ""
                }
                step[0].isDigit() -> text = typed.orEmpty() + step
                typed == null && step == "Enter" -> text = ""
                else -> {
                    val next = row + if (step == "ArrowUp") -1 else 1
                    if (!typed.isNullOrEmpty() && typed != "10$row") log += "sum r$row $typed"
                    if (typed != null) text = if (next in 0 until size) "" else null
                    row = next.coerceIn(0, size - 1)
                }
            }
        }
    }

    private fun plainAt(): Offset {
        val field = nodes().first { it.boundsInWindow.width == 40f && SemanticsActions.SetText in it.config }
        return field.boundsInWindow.center
    }

    private fun frame() {
        dispatcher.scheduler.runCurrent()
        time += 16_000_000L
        scene?.render(time)
    }

    /** The input of the open field gets the focus of the [page]. */
    private fun FakePage.enterField() {
        frames()
        active = table.field.given.let { FakeElement(it.text, it.selection) }
        frame()
    }

    private fun write(column: String, item: Item, text: String): Boolean {
        writes += "$column ${item.id} $text"
        onWrite()
        return accepts
    }

    private fun frames() = repeat(8) {
        dispatcher.scheduler.runCurrent()
        time += 16_000_000L
        scene?.render(time)
    }

    private fun advance(millis: Long) {
        dispatcher.scheduler.advanceTimeBy(millis)
        frames()
    }

    private fun at(row: Int, column: String = "name"): Offset {
        val slot = table.view.slots[table.view.columns.indexOf(column)]
        return Offset(slot.x + slot.width / 2, table.view.origin.y + row * 36f + 18f - table.scrollPx())
    }

    private fun pointer(
        type: PointerEventType,
        position: Offset,
        button: PointerButton = PointerButton.Primary,
        ctrl: Boolean = false,
        meta: Boolean = false,
        shift: Boolean = false,
        pointer: PointerType = PointerType.Mouse,
    ) {
        // A moving finger is still down: the scene takes that from the buttons.
        val down = type == PointerEventType.Press || (type == PointerEventType.Move && pointer == PointerType.Touch)
        scene!!.sendPointerEvent(
            type,
            position,
            type = pointer,
            timeMillis = time / 1_000_000,
            buttons = PointerButtons(
                isPrimaryPressed = down && button == PointerButton.Primary,
                isSecondaryPressed = down && button == PointerButton.Secondary,
            ),
            keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = ctrl, isMetaPressed = meta, isShiftPressed = shift),
            button = button,
        )
    }

    private fun click(
        position: Offset,
        button: PointerButton = PointerButton.Primary,
        ctrl: Boolean = false,
        meta: Boolean = false,
        shift: Boolean = false,
    ) {
        pointer(PointerEventType.Press, position, button, ctrl, meta, shift)
        pointer(PointerEventType.Release, position, button, ctrl, meta, shift)
        frames()
    }

    private fun send(key: Key, code: Int = 0, ctrl: Boolean = false, shift: Boolean = false): Boolean {
        fun event(type: KeyEventType) =
            KeyEvent(key, type, codePoint = code, isCtrlPressed = ctrl, isShiftPressed = shift)
        val taken = scene!!.sendKeyEvent(event(KeyEventType.KeyDown))
        scene!!.sendKeyEvent(event(KeyEventType.KeyUp))
        return taken
    }

    private fun press(key: Key, ctrl: Boolean = false, shift: Boolean = false): Boolean =
        send(key, ctrl = ctrl, shift = shift).also { frames() }

    private fun edit(row: String, column: String, typed: String = "") {
        table.edit(row, column, typed)
        frames()
    }

    @Test
    fun `WHEN a cell is clicked EXPECT the row current and the hit reported`() {
        // Prepare
        show()
        val expected = Triple("r1", listOf("r1"), listOf("Click r1 sum"))

        // Do
        click(at(1, "sum"))
        val actual = Triple(table.current, currents.toList(), hits.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell is clicked twice EXPECT a click and a double click`() {
        // Prepare
        show()
        val expected = listOf("Click r1 name", "DoubleClick r1 name")

        // Do
        click(at(1))
        click(at(1))
        val actual = hits

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows are Ctrl+clicked and Shift+clicked EXPECT them marked without the group`() {
        // Prepare
        show()
        val expected = setOf("r0", "r1", "r3")

        // Do
        click(at(0), ctrl = true)
        click(at(3), shift = true)
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the right button is pressed EXPECT a menu`() {
        // Prepare
        show()
        val expected = listOf("Menu r1 name") to "r1"

        // Do
        click(at(1), button = PointerButton.Secondary)
        val actual = hits.toList() to table.current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+click comes as the primary button on Apple EXPECT a menu and no mark`() {
        // Prepare
        apple = true
        show()
        val expected = listOf("Menu r1 name") to emptySet<String>()

        // Do
        click(at(1), ctrl = true)
        val actual = hits.toList() to table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is Cmd+clicked on Apple EXPECT it marked`() {
        // Prepare
        apple = true
        show()
        val expected = setOf("r1")

        // Do
        click(at(1), meta = true)
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a check box is clicked EXPECT the row marked and no hit`() {
        // Prepare
        show()
        val expected = setOf("r1") to emptyList<String>()

        // Do
        click(at(1, "check"))
        val actual = table.marked to hits.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a finger taps a row EXPECT a click`() {
        // Prepare
        show()
        val expected = listOf("Click r1 name")

        // Do
        pointer(PointerEventType.Press, at(1), pointer = PointerType.Touch)
        pointer(PointerEventType.Release, at(1), pointer = PointerType.Touch)
        frames()
        val actual = hits

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a finger scrolls the list EXPECT no click`() {
        // Prepare
        show()
        val start = at(5)
        val expected = emptyList<String>() to true

        // Do
        pointer(PointerEventType.Press, start, pointer = PointerType.Touch)
        (1..6).forEach {
            pointer(PointerEventType.Move, start - Offset(0f, it * 20f), pointer = PointerType.Touch)
            frames()
        }
        pointer(PointerEventType.Release, start - Offset(0f, 120f), pointer = PointerType.Touch)
        frames()
        val actual = hits.toList() to (table.scrollPx() > 0f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a finger is held on a row EXPECT a menu and no click`() {
        // Prepare
        show()
        val expected = listOf("Menu r1 name")

        // Do
        pointer(PointerEventType.Press, at(1), pointer = PointerType.Touch)
        advance(700)
        pointer(PointerEventType.Release, at(1), pointer = PointerType.Touch)
        frames()
        val actual = hits

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows and End are pressed EXPECT the current row to move and be shown`() {
        // Prepare
        show()
        click(at(0))
        val expected = listOf("r0", "r1", "r29", "r28") to true

        // Do
        press(Key.DirectionDown)
        press(Key.MoveEnd)
        press(Key.DirectionUp)
        val actual = currents.toList() to (table.scrollPx() > 0f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Shift+arrow and Space are pressed EXPECT the marks to follow`() {
        // Prepare
        show()
        click(at(0))
        val expected = setOf("r1")

        // Do
        press(Key.DirectionDown, shift = true)
        press(Key.DirectionUp)
        press(Key.Spacebar)
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc follows Ctrl+A EXPECT the marks dropped and only that Esc taken`() {
        // Prepare
        show()
        click(at(0))
        val expected = listOf(true, true, false)

        // Do
        press(Key.A, ctrl = true)
        val marked = table.marked.size == 29
        val first = press(Key.Escape)
        val second = press(Key.Escape)
        val actual = listOf(marked, first, second)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a key the table has no use for is pressed EXPECT it passed to the caller`() {
        // Prepare
        show()
        click(at(0))
        val expected = listOf(Key.C)

        // Do
        press(Key.C)
        val actual = keys

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the list empties under the cursor EXPECT arrows and edit to do nothing`() {
        // Prepare
        show()
        click(at(4))
        val expected = "r5" to null

        // Do
        rows = emptyList()
        // Before the composition has seen the change, and after it.
        send(Key.DirectionDown)
        table.reveal("r4")
        frames()
        press(Key.DirectionDown)
        press(Key.PageDown)
        press(Key.Spacebar)
        edit("r4", "name")
        val actual = table.current to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter ends a field EXPECT the text written and the field below open`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42") to MtCell("r1", "sum")

        // Do
        press(Key.Enter)
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Shift+Enter ends a field EXPECT the field above open`() {
        // Prepare
        show()
        click(at(1))
        edit("r1", "sum")
        val expected = MtCell("r0", "sum")

        // Do
        press(Key.Enter, shift = true)
        val actual = table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text is not changed EXPECT nothing written`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "name")
        val expected = emptyList<String>()

        // Do
        press(Key.Enter)
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab and Shift+Tab move between columns EXPECT each column written from its own field`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "name", typed = "a")
        val expected = listOf("name r0 a") to MtCell("r0", "name")

        // Do
        press(Key.Tab)
        val next = table.editing
        press(Key.Tab, shift = true)
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(MtCell("r0", "sum"), next)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab is pressed on the last column of a row EXPECT the first field of the next row`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = MtCell("r1", "name")

        // Do
        press(Key.Tab)
        val actual = table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc ends a field EXPECT nothing written and arrows to work`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(emptyList<String>(), null, "r1")

        // Do
        press(Key.Escape)
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = Triple(writes.toList(), editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text is not accepted EXPECT the field to stay`() {
        // Prepare
        accepts = false
        show()
        click(at(0))
        edit("r0", "sum", typed = "x")
        val expected = MtCell("r0", "sum")

        // Do
        press(Key.Enter)
        val actual = table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed after a rejected field lost the focus EXPECT it closed`() {
        // Prepare
        accepts = false
        show()
        click(at(0))
        edit("r0", "sum", typed = "x")
        click(at(3))
        val expected = MtCell("r0", "sum") to null

        // Do
        val kept = table.editing
        press(Key.Escape)
        val actual = kept to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another row is clicked during an edit EXPECT the text written and arrows to work`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "name", typed = "new")
        val expected = Triple(listOf("name r0 new"), null, "r4")

        // Do
        click(at(3))
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = Triple(writes.toList(), editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN something else takes the focus during an edit EXPECT the text written and the focus left there`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42") to true

        // Do
        outside.requestFocus()
        frames()
        val actual = writes.toList() to outsideFocused

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN keys are typed before the field has the focus EXPECT them in the field`() {
        // Prepare
        show()
        click(at(0))
        val expected = listOf("sum r0 471")

        // Do
        table.edit("r0", "sum", typed = "4")
        send(Key.Seven, code = '7'.code)
        send(Key.One, code = '1'.code)
        send(Key.Enter)
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited row disappears EXPECT nothing written and arrows to work`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(emptyList<String>(), null, "r1")

        // Do
        rows = rows.drop(1)
        frames()
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = Triple(writes.toList(), editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited column disappears EXPECT the text written and arrows to work`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), null, "r1")

        // Do
        withSum = false
        frames()
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = Triple(writes.toList(), editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a field is closed before it got the focus EXPECT arrows to work`() {
        // Prepare
        show()
        click(at(0))
        val expected = "r1"

        // Do
        table.edit("r0", "sum")
        table.closeEditor()
        frames()
        press(Key.DirectionDown)
        val actual = table.current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the caller closes a focused field EXPECT arrows to work`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = "r1"

        // Do
        table.closeEditor()
        frames()
        press(Key.DirectionDown)
        val actual = table.current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter ends the field of the last row EXPECT it closed and arrows to work`() {
        // Prepare
        show()
        click(at(0))
        press(Key.MoveEnd)
        edit("r29", "sum")
        val expected = null to "r28"

        // Do
        press(Key.Enter)
        val editing = table.editing
        press(Key.DirectionUp)
        val actual = editing to table.current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed above a row that cannot be edited EXPECT the next editable one opened`() {
        // Prepare
        locked = setOf("sum r1", "sum r2")
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), MtCell("r3", "sum"), "r3")

        // Do
        press(Key.Enter)
        val actual = Triple(writes.toList(), table.editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Shift+Enter is pressed below a row that cannot be edited EXPECT the editable one above it opened`() {
        // Prepare
        locked = setOf("sum r1", "sum r2")
        show()
        click(at(3))
        edit("r3", "sum", typed = "42")
        val expected = listOf("sum r3 42") to MtCell("r0", "sum")

        // Do
        press(Key.Enter, shift = true)
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows move the fields past a cell that cannot be edited EXPECT it skipped both ways`() {
        // Prepare
        arrows = true
        locked = setOf("sum r1")
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = MtCell("r2", "sum") to MtCell("r0", "sum")

        // Do
        press(Key.DirectionDown)
        val below = table.editing
        press(Key.DirectionUp)
        val actual = below to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no row below can be edited EXPECT the field closed after writing`() {
        // Prepare
        locked = (1..29).map { "sum r$it" }.toSet()
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), null, "r1")

        // Do
        press(Key.Enter)
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = Triple(writes.toList(), editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab passes a cell that cannot be edited EXPECT it skipped`() {
        // Prepare
        locked = setOf("sum r0", "name r1")
        show()
        click(at(0))
        edit("r0", "name", typed = "a")
        val expected = listOf("name r0 a") to MtCell("r1", "sum")

        // Do
        press(Key.Tab)
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Shift+Tab passes a cell that cannot be edited EXPECT it skipped`() {
        // Prepare
        locked = setOf("sum r0", "name r1")
        show()
        click(at(1))
        edit("r1", "sum", typed = "42")
        val expected = listOf("sum r1 42") to MtCell("r0", "name")

        // Do
        press(Key.Tab, shift = true)
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit is asked for a cell that cannot be edited EXPECT nothing opened`() {
        // Prepare
        locked = setOf("sum r1")
        show()
        click(at(0))
        val expected = Triple(null, null, "r0")

        // Do
        table.edit("r1", "sum")
        val plain = table.editing
        table.edit("r1", "sum", typed = "4")
        val typed = table.editing
        frames()
        val actual = Triple(plain, typed, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every row is closed to edits EXPECT nothing opened and arrows to work`() {
        // Prepare
        rows = List(5_000) { Item("r$it", "name $it", "$it", closed = true) }
        show()
        click(at(0))
        val expected = null to "r1"

        // Do
        edit("r0", "sum", typed = "4")
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = editing to table.current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell stops being editable while typing EXPECT the field dropped without writing`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(emptyList<String>(), null, "r1")

        // Do
        rows = rows.map { if (it.id == "r0") it.copy(closed = true) else it }
        frames()
        val editing = table.editing
        press(Key.DirectionDown)
        val actual = Triple(writes.toList(), editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter comes before the table has seen the cell closed EXPECT the field dropped without writing`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = emptyList<String>() to null

        // Do
        locked = setOf("sum r0")
        send(Key.Enter)
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write closes the cell Enter leads to EXPECT the field closed`() {
        // Prepare
        onWrite = { locked = setOf("sum r1") }
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42") to null

        // Do
        press(Key.Enter)
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the bounds of a cell are asked EXPECT its place in the window or nothing`() {
        // Prepare
        show()
        val expected = at(1, "sum") to null

        // Do
        val actual = table.boundsOf("r1", "sum")?.center to table.boundsOf("gone", "sum")

        // Check
        assertEquals(expected, actual)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene!!.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun says(text: String): Boolean =
        nodes().any { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }

    private fun row(description: String): SemanticsNode =
        nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(description) }

    @Test
    fun `WHEN a letter is typed in a field EXPECT the caller not to hear it`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "name", typed = "x")
        val expected = emptyList<Key>() to MtCell("r0", "name")

        // Do
        press(Key.C)
        press(Key.Delete)
        press(Key.Z, ctrl = true)
        val actual = keys.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table leaves the screen with a changed field EXPECT the text written once`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42") to null

        // Do
        shown = false
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the whole screen is disposed with a changed field EXPECT the text written once`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42")

        // Do
        scene!!.close()
        scene = null
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table leaves after Esc EXPECT nothing written`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = emptyList<String>()

        // Do
        press(Key.Escape)
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table leaves with an unchanged field EXPECT nothing written`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = emptyList<String>()

        // Do
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table leaves with a text that is not accepted EXPECT it dropped after one try`() {
        // Prepare
        accepts = false
        show()
        click(at(0))
        edit("r0", "sum", typed = "x")
        val expected = listOf("sum r0 x") to null

        // Do
        shown = false
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table leaves after Enter EXPECT the text written once`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42")

        // Do
        press(Key.Enter)
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table gets lower during an edit EXPECT the field to stay in view`() {
        // Prepare
        show()
        click(at(6))
        edit("r6", "sum")
        val expected = true

        // Do
        tableHeight = 150
        frames()
        val cell = table.boundsOf("r6", "sum")!!
        val actual = cell.top >= table.view.origin.y && cell.bottom <= 150f

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the finger moves after a long press EXPECT the list not to scroll`() {
        // Prepare
        show()
        val start = at(5)
        val expected = 0f to listOf("Menu r5 name")

        // Do
        pointer(PointerEventType.Press, start, pointer = PointerType.Touch)
        advance(700)
        (1..6).forEach {
            pointer(PointerEventType.Move, start - Offset(0f, it * 20f), pointer = PointerType.Touch)
            frames()
        }
        pointer(PointerEventType.Release, start - Offset(0f, 120f), pointer = PointerType.Touch)
        frames()
        val actual = table.scrollPx() to hits.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows move the fields EXPECT Down and Up to write and go`() {
        // Prepare
        arrows = true
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), MtCell("r1", "sum"), MtCell("r0", "sum"))

        // Do
        press(Key.DirectionDown)
        val below = table.editing
        press(Key.DirectionUp)
        val actual = Triple(writes.toList(), below, table.editing)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pointer rests on a cell EXPECT its hint after a delay`() {
        // Prepare
        show()
        val expected = false to true

        // Do
        pointer(PointerEventType.Move, at(1, "sum"))
        advance(400)
        val early = says("hint r1")
        advance(300)
        val actual = early to says("hint r1")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the list scrolls EXPECT the hint hidden`() {
        // Prepare
        show()
        pointer(PointerEventType.Move, at(1, "sum"))
        advance(700)
        val expected = true to false

        // Do
        val before = says("hint r1")
        table.list.requestScrollToItem(3)
        frames()
        val actual = before to says("hint r1")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the button is pressed EXPECT the hint hidden until another cell`() {
        // Prepare
        show()
        pointer(PointerEventType.Move, at(1, "sum"))
        advance(700)
        val expected = Triple(true, false, true)

        // Do
        val before = says("hint r1")
        click(at(1, "sum"))
        advance(700)
        val pressed = says("hint r1")
        pointer(PointerEventType.Move, at(2, "sum"))
        advance(700)
        val actual = Triple(before, pressed, says("hint r2"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is clicked and long clicked by semantics EXPECT a click and a menu`() {
        // Prepare
        show()
        val expected = listOf("Click r1 name", "Menu r1 name", "Menu r1 name") to "r1"

        // Do
        row("name 1").config[SemanticsActions.OnClick].action!!.invoke()
        row("name 1").config[SemanticsActions.OnLongClick].action!!.invoke()
        row("name 1").config[SemanticsActions.CustomActions].single { it.label == "Меню" }.action()
        val actual = hits.toList() to table.current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is marked EXPECT it selected for semantics`() {
        // Prepare
        show()
        val expected = false to true

        // Do
        val before = row("name 1").config[SemanticsProperties.Selected]
        click(at(1, "check"))
        val actual = before to row("name 1").config[SemanticsProperties.Selected]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the action key of the keyboard is pressed twice EXPECT the text written once and the second field below open`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42") to MtCell("r2", "sum")
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Сумма") }
        val action = field.config[SemanticsActions.OnImeAction].action!!

        // Do
        action.invoke()
        // Again, without a frame: as Enter twice.
        action.invoke()
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a field opens with a typed letter EXPECT its text followed from that letter`() {
        // Prepare
        show()
        val expected = listOf("5", "57")

        // Do
        edit("r1", "name", "5")
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Название") }
        field.config[SemanticsActions.InsertTextAtCursor].action!!.invoke(AnnotatedString("7"))
        frames()
        val actual = texts.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a field opens as it is EXPECT its text told at once`() {
        // Prepare
        show()
        val expected = listOf("name 1")

        // Do
        edit("r1", "name")
        val actual = texts.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parts are drawn in an end column EXPECT them from right to left as high as the row`() {
        // Prepare
        val bounds = mutableListOf<Rect>()
        parts = {
            part(20.dp) { if (bounds.isEmpty()) bounds += it }
            part(10.dp) { if (bounds.size == 1) bounds += it }
        }
        show()
        val slot = table.view.slots.last()
        val right = slot.x + slot.width
        val expected = listOf(Rect(right - 20f, 0f, right, 36f), Rect(right - 37f, 0f, right - 27f, 36f))

        // Do
        val actual = bounds.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a pill is drawn EXPECT its capsule to take room before the next part`() {
        // Prepare
        var bounds: Rect? = null
        parts = {
            pill("1", Color.Red, Color.White)
            part(10.dp) { bounds = bounds ?: it }
        }
        val scene = show()
        val slot = table.view.slots.last()
        val right = (slot.x + slot.width).toInt()
        val expected = Color.Red.toArgb() to true

        // Do
        val image = scene.render(time).toComposeImageBitmap().toPixelMap()
        // Inside the padding of the capsule, left of its text; the second row has no cursor or hover.
        val pixel = image[right - 4, (table.view.origin.y + 36 + 18).toInt()].toArgb()
        val actual = pixel to (bounds!!.right <= right - 18 - 7)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a sign has a circle of its own EXPECT its icon in the colour it was given`() {
        // Prepare
        parts = { avatar("credit_card", Color.Blue, circle = Color.Red) }
        val scene = show()
        val slot = table.view.slots.last()
        val right = (slot.x + slot.width).toInt()
        val top = (table.view.origin.y + 36).toInt()
        val expected = true to true

        // Do
        val image = scene.render(time).toComposeImageBitmap().toPixelMap()
        val pixels = (slot.x.toInt() until right).flatMap { x -> (top until top + 36).map { image[x, it] } }
        val circle = pixels.any { it.red > 0.8f && it.green < 0.1f && it.blue < 0.2f }
        val icon = pixels.any { it.blue > 0.8f && it.green < 0.1f && it.red < 0.2f }
        val actual = circle to icon

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no room for a part EXPECT it not drawn`() {
        // Prepare
        var drawn = false
        parts = { part(200.dp) { drawn = true } }
        show()
        val expected = false

        // Do
        val actual = drawn

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no room for a pill EXPECT its text without the capsule`() {
        // Prepare
        parts = { pill("a very long amount that does not fit", Color.Red, Color.Green) }
        val scene = show()
        val slot = table.view.slots.last()
        val top = (table.view.origin.y + 36).toInt()
        val expected = false to true

        // Do
        val image = scene.render(time).toComposeImageBitmap().toPixelMap()
        val pixels = (slot.x.toInt() until (slot.x + slot.width).toInt()).flatMap { x -> (top until top + 36).map { image[x, it] } }
        val capsule = pixels.any { it.red > 0.8f && it.green < 0.2f && it.blue < 0.2f }
        val text = pixels.any { it.green > 0.7f && it.red < 0.5f && it.blue < 0.5f }
        val actual = capsule to text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited column disappears and the table leaves after it EXPECT the text written once`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42")

        // Do
        withSum = false
        frames()
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited column disappears together with the table EXPECT the text written once`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42")

        // Do
        withSum = false
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited column comes back EXPECT the text written once and the field closed`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = listOf("sum r0 42") to null

        // Do
        withSum = false
        frames()
        withSum = true
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited column disappears with an unchanged text EXPECT nothing written`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = emptyList<String>()

        // Do
        withSum = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edited column disappears together with the row EXPECT nothing written`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = emptyList<String>() to null

        // Do
        withSum = false
        rows = rows.drop(1)
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is selected by its key EXPECT it current and in view without a report`() {
        // Prepare
        show()
        click(at(0))
        currents.clear()
        val expected = Triple("r25", emptyList<String>(), true)

        // Do
        table.select("r25")
        frames()
        val actual = Triple(table.current, currents.toList(), at(25).y in 30f..TABLE_HEIGHT.toFloat())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a key out of the list is selected EXPECT the current row kept`() {
        // Prepare
        show()
        click(at(1))
        val expected = "r1"

        // Do
        table.select("gone")
        val actual = table.current

        // Check
        assertEquals(expected, actual)
    }

    /** Without a frame between the keys: «⏎» — Enter, «⇥» — Tab, «⌫» — Backspace, «⎋» — Esc, «↓» — the arrow. */
    private fun sendAtOnce(text: String) = text.forEach { char ->
        val key = when (char) {
            '⏎' -> Key.Enter
            '⇥' -> Key.Tab
            '⌫' -> Key.Backspace
            '⎋' -> Key.Escape
            '↓' -> Key.DirectionDown
            else -> null
        }
        // A character comes to a field with the focus as a text, and before that as a key.
        val field = if (table.field.focused) nodes().firstOrNull { SemanticsActions.InsertTextAtCursor in it.config } else null
        when {
            key != null -> send(key)
            field != null -> field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString(char.toString()))
            else -> send(Key.A, char.code)
        }
    }

    @Test
    fun `WHEN five digits follow Enter without a frame EXPECT all of them in the next cell`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), MtCell("r1", "sum"), "12345")

        // Do
        sendAtOnce("⏎12345")
        frames()
        val actual = Triple(writes.toList(), table.editing, fieldText())

        // Check
        assertEquals(expected, actual)
    }

    private val undo = MtShortcut(Key.Z, command = true)

    /** Ctrl+Z as the only key, or among others sent without a frame. */
    private fun sendUndo(key: Key = Key.Z, char: Char = 'z') = send(key, char.code, ctrl = true)

    private fun showRooted() {
        rooted = true
        show()
        click(at(0))
    }

    @Test
    fun `WHEN Ctrl+Z pressed in an untouched field EXPECT it closed and the shortcut passed on once`() {
        // Prepare
        showRooted()
        edit("r0", "sum")
        val expected = Triple(emptyList<String>(), null, listOf(undo))

        // Do
        sendUndo()
        frames()
        val actual = Triple(writes.toList(), table.editing, passed.toList())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows Enter without a frame EXPECT the next field closed unwritten and one shortcut`() {
        // Prepare
        showRooted()
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), null, listOf(undo))

        // Do
        sendAtOnce("⏎")
        sendUndo()
        frames()
        val actual = Triple(writes.toList(), table.editing, passed.toList())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows Enter on the last row without a frame EXPECT the shortcut passed on`() {
        // Prepare
        showRooted()
        edit("r29", "sum", typed = "42")
        val expected = Triple(listOf("sum r29 42"), null, listOf(undo))

        // Do
        sendAtOnce("⏎")
        sendUndo()
        frames()
        val actual = Triple(writes.toList(), table.editing, passed.toList())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed twice before the field took the focus EXPECT it passed on twice`() {
        // Prepare
        showRooted()
        edit("r0", "sum", typed = "42")
        val expected = null to listOf(undo, undo)

        // Do
        sendAtOnce("⏎")
        sendUndo()
        sendUndo()
        frames()
        val actual = table.editing to passed.toList()

        // Check
        assertEquals<Pair<MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN a change is typed back and Ctrl+Z pressed EXPECT the field closed unwritten`() {
        // Prepare
        showRooted()
        edit("r1", "sum")
        val field = nodes().first { SemanticsActions.InsertTextAtCursor in it.config }
        val expected = Triple(emptyList<String>(), null, listOf(undo))

        // Do
        field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString("5"))
        frames()
        field.config[SemanticsActions.SetText].action!!(AnnotatedString("1"))
        frames()
        sendUndo()
        frames()
        val actual = Triple(writes.toList(), table.editing, passed.toList())

        // Check
        assertEquals<Triple<List<String>, MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed in a changed field EXPECT its own text back and nothing passed on`() {
        // Prepare
        showRooted()
        edit("r0", "sum", typed = "42")
        val expected = Triple(emptyList<String>(), MtCell("r0", "sum") to "0", emptyList<MtShortcut>())

        // Do
        sendUndo()
        frames()
        val actual = Triple(writes.toList(), table.editing to fieldText(), passed.toList())

        // Check
        assertEquals<Triple<List<String>, Pair<MtCell<String>?, String?>, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows a change without a frame EXPECT the text of the cell back`() {
        // Prepare
        showRooted()
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), MtCell("r1", "sum") to "1", emptyList<MtShortcut>())

        // Do
        sendAtOnce("⏎5")
        sendUndo()
        frames()
        val actual = Triple(writes.toList(), table.editing to fieldText(), passed.toList())

        // Check
        assertEquals<Triple<List<String>, Pair<MtCell<String>?, String?>, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed with a Russian letter on the key EXPECT it passed on`() {
        // Prepare
        showRooted()
        edit("r0", "sum")
        val expected = null to listOf(undo)

        // Do
        sendUndo(Key.Unknown, 'я')
        frames()
        val actual = table.editing to passed.toList()

        // Check
        assertEquals<Pair<MtCell<String>?, List<MtShortcut>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z pressed in a field outside the table EXPECT it left to the field`() {
        // Prepare
        showRooted()
        plain.requestFocus()
        frames()
        val expected = emptyList<MtShortcut>()

        // Do
        sendUndo()
        frames()
        val actual = passed.toList()

        // Check
        assertEquals<List<MtShortcut>>(expected, actual)
    }

    @Test
    fun `WHEN Esc reaches the field in any way EXPECT the cancel told once for each`() {
        // Prepare
        show()
        click(at(0))
        val expected = listOf("r0", "r1") to emptyList<String>()

        // Do
        // Into a focused field, then one taken before the next field got the focus.
        edit("r0", "sum", typed = "12+")
        press(Key.Escape)
        edit("r0", "sum", typed = "42")
        sendAtOnce("⏎12+⎋")
        frames()
        val actual = cancels.toList() to writes.filterNot { it == "sum r0 42" }

        // Check
        assertEquals<Pair<List<String>, List<String>>>(expected, actual)
    }

    private fun fieldText(): String? = nodes().firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text }

    @Test
    fun `WHEN two amounts are typed without a frame EXPECT each written once and whole`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = Triple(listOf("sum r0 450", "sum r1 +5000", "sum r2 30000/2"), MtCell("r3", "sum"), "1,5")

        // Do
        sendAtOnce("⏎")
        writes.clear()
        table.edit("r0", "sum")
        sendAtOnce("450⏎+5000⏎30000/2⏎17⌫,5")
        // Each field takes some frames to open and to pass the rest on.
        repeat(4) { frames() }
        val actual = Triple(writes.toList(), table.editing, fieldText())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Backspace comes first after Enter EXPECT the old text of the next cell gone`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "name", typed = "a")
        val expected = "bc"

        // Do
        sendAtOnce("⏎⌫bc")
        frames()
        val actual = fieldText()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab and an arrow end the text typed after Enter EXPECT it written to its own cells`() {
        // Prepare
        arrows = true
        show()
        click(at(0))
        edit("r0", "name", typed = "a")
        val expected = Pair(listOf("name r0 a", "name r1 b", "sum r1 7", "sum r2 8"), MtCell("r3", "sum"))

        // Do
        sendAtOnce("⏎b⇥7↓8⏎")
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc follows Enter at once EXPECT the next cell closed and nothing typed after it written`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), null, "r1")

        // Do
        sendAtOnce("⏎99⎋5⏎")
        frames()
        val actual = Triple(writes.toList(), table.editing, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no next cell EXPECT the digits after Enter written nowhere`() {
        // Prepare
        rows = rows.take(2)
        show()
        click(at(1))
        edit("r1", "sum", typed = "42")
        val expected = listOf("sum r1 42") to null

        // Do
        sendAtOnce("⏎12345⏎")
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    /** The input behind the field of «Сумма»: it changes the text without any key event. */
    private fun sumInput(): (String) -> Unit {
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Сумма") }
        return { field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString(it)) }
    }

    @Test
    fun `WHEN the field in a browser reports the text of the closed cell EXPECT the next one whole and nothing of it written`() {
        // Prepare
        rows = rows.map { it.copy(sum = "${it.id.drop(1)}5500") }
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = Triple("15500", listOf("sum r0 12"), MtCell("r3", "sum"))

        // Do
        page.press("1", "2", "Enter")
        // Nothing was left to the field: whatever it says is old.
        table.hear(TextFieldValue("05500", TextRange(5)))
        table.hear(TextFieldValue("0550", TextRange(4)))
        frames()
        val opened = fieldText()
        page.press("Enter", "Enter")
        frames()
        val actual = Triple(opened, writes.toList(), table.editing)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an on-screen keyboard types right after Enter EXPECT its characters in the next cell`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        val input = sumInput()
        val expected = listOf("sum r0 42") to "+50"

        // Do
        sendAtOnce("⏎")
        "+50".forEach { input(it.toString()) }
        frames()
        val actual = writes.toList() to fieldText()

        // Check
        assertEquals(expected, actual)
    }

    /** A text the user has not typed must not get into the cell, however it came to the field. */
    private fun foreignText() {
        val page = paged()
        show()
        click(at(0))
        edit("r1", "sum")
        page.enterField()
        table.hear(TextFieldValue("7", TextRange(1)))
        frames()
    }

    @Test
    fun `WHEN Enter or Tab leaves a cell the user has not changed EXPECT nothing written`() {
        // Prepare
        foreignText()
        val expected = Triple("1", emptyList<String>(), MtCell("r3", "sum"))

        // Do
        val text = fieldText()
        press(Key.Enter)
        press(Key.Enter)
        val editing = table.editing
        press(Key.Tab)
        val actual = Triple(text, writes.toList(), editing)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell the user has not changed loses the focus EXPECT nothing written`() {
        // Prepare
        foreignText()
        val expected = emptyList<String>() to null

        // Do
        outside.requestFocus()
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table goes away over a cell the user has not changed EXPECT nothing written`() {
        // Prepare
        foreignText()
        val expected = emptyList<String>()

        // Do
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the column goes away over a cell the user has not changed EXPECT nothing written`() {
        // Prepare
        foreignText()
        val expected = emptyList<String>()

        // Do
        withSum = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text is pasted into an untouched cell EXPECT it written whole`() {
        // Prepare
        rows = rows.map { if (it.id == "r2") it.copy(sum = "15200") else it }
        show()
        click(at(0))
        edit("r1", "sum")
        val expected = listOf("sum r1 1500", "sum r2 15201")

        // Do
        // Both begin as the old text does.
        sumInput()("1500")
        frames()
        press(Key.Enter)
        sumInput()("15201")
        frames()
        press(Key.Enter)
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    /** As a page gives the keys: one after another, with no frame between. */
    private fun pageKeys(vararg keys: EarlyKey) = keys.forEach { table.press(it) }

    @Test
    fun `WHEN the keys of the page come with no frame between EXPECT every text in its own cell`() {
        // Prepare
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = Triple(listOf("sum r0 4504", "sum r1 78"), MtCell("r2", "sum"), "3")

        // Do
        pageKeys(
            EarlyKey.Text("4"), EarlyKey.Text("5"), EarlyKey.Text("8"), EarlyKey.Backspace, EarlyKey.Text("0"), EarlyKey.Text("4"),
            EarlyKey.Enter(shift = false), EarlyKey.Text("7"), EarlyKey.Text("8"), EarlyKey.Enter(shift = false), EarlyKey.Text("3"),
        )
        repeat(4) { frames() }
        val actual = Triple(writes.toList(), table.editing, fieldText())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text is refused EXPECT the keys after Enter in the same cell`() {
        // Prepare
        accepts = false
        show()
        click(at(0))
        edit("r0", "sum")
        val expected = MtCell("r0", "sum") to "+50077"

        // Do
        pageKeys(EarlyKey.Text("+500"), EarlyKey.Enter(shift = false), EarlyKey.Text("7"), EarlyKey.Text("7"), EarlyKey.Enter(shift = false))
        frames()
        val actual = table.editing to fieldText()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the field reports before it was given the last keys EXPECT them kept`() {
        // Prepare
        show()
        click(at(0))
        edit("r1", "sum")
        val expected = Triple("45", "456", listOf("sum r1 4566"))

        // Do
        pageKeys(EarlyKey.Text("4"), EarlyKey.Text("5"))
        // The cursor moves, and a character comes from an on-screen keyboard: both know only the old text.
        table.hear(TextFieldValue("1", TextRange(1)))
        val moved = table.input.open?.value?.text
        table.hear(TextFieldValue("16", TextRange(2)))
        val typed = table.input.open?.value?.text
        pageKeys(EarlyKey.Text("6"), EarlyKey.Enter(shift = false))
        val actual = Triple(moved, typed, writes.toList())

        // Check
        assertEquals<Triple<String?, String?, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN characters come to an open cell whose text is not selected yet EXPECT the first to replace it`() {
        // Prepare
        rows = rows.map { it.copy(sum = "100") }
        show()
        click(at(0))
        edit("r0", "sum", typed = "42")
        press(Key.Enter)
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Сумма") }
        field.config[SemanticsActions.SetSelection].action!!(3, 3, false)
        frames()
        val expected = listOf("sum r0 42", "sum r1 534")

        // Do
        "534".forEach {
            field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString(it.toString()))
            frames()
        }
        press(Key.Enter)
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the cursor is placed in an open cell EXPECT what is typed to go there`() {
        // Prepare
        rows = rows.map { if (it.id == "r1") it.copy(sum = "100") else it }
        show()
        click(at(0))
        edit("r1", "sum")
        press(Key.MoveEnd)
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Сумма") }
        val expected = "1005"

        // Do
        field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString("5"))
        frames()
        val actual = fieldText()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a closed field is typed into EXPECT it to write nothing more`() {
        // Prepare
        rows = rows.take(2)
        show()
        click(at(1))
        edit("r1", "sum", typed = "42")
        val field = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Сумма") }
        val expected = listOf("sum r1 42")

        // Do
        sendAtOnce("⏎")
        field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString("9"))
        field.config[SemanticsActions.OnImeAction].action!!()
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pasted text goes on from the old one EXPECT it written whole and once`() {
        // Prepare
        val pasted = listOf("1500" to "15000", "1500" to "15005", "150" to "1500", "Кофе" to "Кофей", "1500" to "45 000", "1500" to "+5000")
        rows = pasted.mapIndexed { index, (old, _) -> Item("r$index", "name", old) }
        show()
        click(at(0))
        val expected = pasted.mapIndexed { index, (_, new) -> "sum r$index $new" }

        // Do
        pasted.forEachIndexed { index, (_, new) ->
            edit("r$index", "sum")
            sumInput()(new)
            frames()
            press(Key.Enter)
        }
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text is pasted right after Enter EXPECT it whole in the next cell and written once`() {
        // Prepare
        rows = List(8) { Item("r$it", "name", "1500") }
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val pasted = listOf("15000", "45 000", "+5000")
        val expected = listOf("sum r0 7") + pasted.mapIndexed { index, text -> "sum r${index + 1} $text" }

        // Do
        page.press("7", "Enter")
        pasted.forEach {
            page.paste(it)
            page.press("Enter")
        }
        repeat(6) { frames() }
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text is pasted over a part and into the middle EXPECT it there and the rest kept`() {
        // Prepare
        rows = List(3) { Item("r$it", "name", "1500") }
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 1770", "sum r1 157700")

        // Do
        // 1[50]0, then 15|00.
        page.press("Home", "ArrowRight")
        page.press(PageKey("ArrowRight", shift = true))
        page.press(PageKey("ArrowRight", shift = true))
        page.paste("77")
        page.press("Enter")
        page.enterField()
        page.press("End", "ArrowLeft", "ArrowLeft")
        page.paste("77")
        page.press("Enter")
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    private val severalAmounts = listOf("11000\t12000", "11000\n12000", "500\n300", "500\t300", "11 000\n120 000", "500\n+300", "500\r\n300")

    @Test
    fun `WHEN several amounts are pasted at once in a browser EXPECT the text kept and nothing written`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val kept = table.input.open!!.value.text
        val expected = severalAmounts.map { kept } to emptyList<String>()

        // Do
        val texts = severalAmounts.map {
            page.paste(it)
            page.press("Enter")
            frames()
            table.input.open?.value?.text
        }
        val actual = texts to writes.toList()

        // Check
        assertEquals<Pair<List<String?>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN several amounts are pasted by the field itself EXPECT the text kept and nothing written`() {
        // Prepare
        show()
        edit("r0", "sum")
        val kept = table.input.open!!.value.text
        val expected = severalAmounts.map { kept } to emptyList<String>()

        // Do
        val texts = severalAmounts.map {
            pasteInto("Сумма", it)
            press(Key.Enter)
            table.input.open?.value?.text
        }
        val actual = texts to writes.toList()

        // Check
        assertEquals<Pair<List<String?>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN one amount is pasted with the end of its line EXPECT it written without that`() {
        // Prepare
        show()
        click(at(0))
        val expected = listOf("sum r0 11000", "sum r1 11 000", "sum r2 1 234 567")

        // Do
        listOf("11000\n", "11 000\t", "1 234 567").forEachIndexed { index, text ->
            edit("r$index", "sum")
            pasteInto("Сумма", text)
            press(Key.Enter)
        }
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is typed after a refused paste EXPECT it written`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 7")

        // Do
        page.paste("500\n300")
        page.press("Enter", "7", "Enter")
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a paste is refused and the text changed after it EXPECT the refusal told and taken back`() {
        // Prepare
        show()
        edit("r0", "sum")
        val expected = listOf("500\n300", null)

        // Do
        pasteInto("Сумма", "500\n300\n")
        val field = nodes().first { SemanticsActions.InsertTextAtCursor in it.config }
        field.config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString("7"))
        frames()
        val actual = refusals.toList()

        // Check
        assertEquals<List<String?>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows a refused paste EXPECT the refusal alone taken back and the next one passed on`() {
        // Prepare
        showRooted()
        edit("r0", "sum")
        val expected = Triple(
            listOf(MtCell("r0", "sum") to emptyList(), null to listOf(undo)),
            listOf("500\n300", null),
            listOf("r0 Unchanged 0"),
        )

        // Do
        pasteInto("Сумма", "500\n300")
        val presses = List(2) {
            sendUndo()
            frames()
            table.editing to passed.toList()
        }
        val actual = Triple(presses, refusals.toList(), closes.toList())

        // Check
        assertEquals<Triple<List<Pair<MtCell<String>?, List<MtShortcut>>>, List<String?>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN lines are pasted into a cell of words EXPECT a space between them`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "name")
        page.enterField()
        val expected = listOf("name r0 до зарплаты")

        // Do
        page.paste("до\r\nзарплаты\n")
        page.press("Enter")
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lines are pasted by the field itself into a cell of words EXPECT a space between them`() {
        // Prepare
        show()
        edit("r0", "name")
        val expected = listOf("name r0 до зарплаты")

        // Do
        pasteInto("Название", "до\nзарплаты\n")
        press(Key.Enter)
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a word is being composed in an empty cell EXPECT it kept as the input method has it`() {
        // Prepare
        rows = rows.map { it.copy(name = "") }
        show()
        click(at(0))
        edit("r0", "name")
        val composing = TextFieldValue("п", TextRange(1), TextRange(0, 1))
        val expected = composing

        // Do
        table.hear(composing)
        val actual = table.input.open?.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell is opened without its table EXPECT the page listened to only when the table comes`() {
        // Prepare
        val page = paged()
        show()
        shown = false
        frames()
        val expected = Triple(0, 1, 0)

        // Do
        table.edit("r0", "sum")
        val without = page.listening
        shown = true
        frames()
        val with = page.listening
        shown = false
        frames()
        page.settle()
        val actual = Triple(without, with, page.listening)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the focus goes away with keys waiting EXPECT them in the text written`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 156")

        // Do
        page.press("1")
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5", "6")
        outside.requestFocus()
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table goes away with keys waiting EXPECT them in the text written`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 15")

        // Do
        page.press("1")
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5")
        shown = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the column goes away with keys waiting EXPECT them in the text written`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 15")

        // Do
        page.press("1")
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5")
        withSum = false
        frames()
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is among the waiting keys EXPECT nothing written`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = emptyList<String>() to null

        // Do
        page.press("1")
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5", "Escape")
        outside.requestFocus()
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows alternate with digits and Enter follows in one frame EXPECT every digit in its place`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 1652")

        // Do
        page.press("1", "2", "ArrowLeft", "5", "ArrowLeft", "6", "Enter")
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    /** Clicks open the cell of 115000, one more click comes in its field after [millis], then an amount is typed. */
    private fun writtenAfterExtraClick(millis: Long, pointer: PointerType = PointerType.Mouse): List<String> {
        rows = rows.map { if (it.id == "r1") it.copy(sum = "115000") else it }
        writes.clear()
        frames()
        val inside = at(1, "sum") + Offset(25f, 0f)
        fun tap() {
            pointer(PointerEventType.Press, inside, pointer = pointer)
            pointer(PointerEventType.Release, inside, pointer = pointer)
        }
        tap()
        val clicked = time
        table.edit("r1", "sum")
        frames()
        time = maxOf(time, clicked + millis * 1_000_000)
        scene!!.render(time)
        tap()
        frames()
        pageKeys(EarlyKey.Text("7"), EarlyKey.Text("7"), EarlyKey.Text("0"))
        frames()
        press(Key.Enter)
        table.closeEditor()
        time += 2_000_000_000
        frames()
        return writes.toList()
    }

    @Test
    fun `WHEN an extra click comes in the field that a click has opened EXPECT the amount typed over whole`() {
        // Prepare
        show()
        val expected = List(4) { listOf("sum r1 770") }

        // Do
        val actual = listOf(130L, 250L, 400L).map { writtenAfterExtraClick(it) } + listOf(writtenAfterExtraClick(200, PointerType.Touch))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the field is clicked later EXPECT the cursor placed inside the amount`() {
        // Prepare
        show()
        val whole = listOf("sum r1 770")

        // Do
        val actual = writtenAfterExtraClick(600)

        // Check
        assertTrue(actual.size == 1 && actual != whole && "770" in actual.single(), "$actual")
    }

    @Test
    fun `WHEN the field reports a text after the cell has closed EXPECT nothing written`() {
        // Prepare
        show()
        edit("r0", "sum")
        val expected = emptyList<String>() to null

        // Do
        table.closeEditor()
        table.hear(TextFieldValue("16", TextRange(2)))
        frames()
        val actual = writes.toList() to table.editing

        // Check
        assertEquals(expected, actual)
    }

    /** The page leaves the keys to Compose, whose dialog or menu lies over the cell that keeps the focus. */
    @Test
    fun `WHEN a dialog or a menu lies over an open cell EXPECT the first to leave the keys to Compose and the second to take them`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val keys = listOf("1", "Enter", "Escape", "Backspace").map { PageKey(it) }
        val expected = listOf(List(4) { false }, List(4) { true }) to (MtCell("r0", "sum") to emptyList<String>())

        // Do
        dialog = true
        frames()
        val overDialog = keys.map { page.press(it) }
        dialog = false
        menu = true
        frames()
        val overMenu = keys.map { page.press(it) }
        val actual = listOf(overDialog, overMenu) to (table.editing to writes.toList())

        // Check
        assertEquals<Pair<List<List<Boolean>>, Pair<MtCell<String>?, List<String>>>>(expected, actual)
    }

    @Test
    fun `WHEN the menu over an open cell closes EXPECT the keys for the cell again`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = listOf("sum r0 7")

        // Do
        menu = true
        frames()
        menu = false
        frames()
        page.press("7", "Enter")
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    /** Cmd+← and Option+→ go to the field: it knows where a line or a word ends. */
    @Test
    fun `WHEN a cursor key with a modifier comes first EXPECT the digit next to the old amount`() {
        // Prepare
        rows = rows.map { it.copy(sum = "1500") }
        val expected = listOf("sum r0 51500", "sum r1 15005")

        // Do
        show()
        edit("r0", "sum")
        send(Key.DirectionLeft, ctrl = true)
        nodes().first { SemanticsActions.SetSelection in it.config }.config[SemanticsActions.SetSelection].action!!(0, 0, false)
        frames()
        sendAtOnce("5⏎")
        frames()
        val page = paged()
        edit("r2", "sum")
        table.finishEditor()
        frames()
        edit("r1", "sum")
        page.press(PageKey("ArrowRight", ctrl = true))
        page.press("5", "Enter")
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell is asked for before the table is shown EXPECT it open with the table`() {
        // Prepare
        val expected = MtCell("r1", "sum") to "7"

        // Do
        onState = { it.edit("r1", "sum", "7") }
        show()
        frames()
        val actual = table.editing to fieldText()

        // Check
        assertEquals<Pair<MtCell<String>?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the listener of the last cell fails EXPECT the table to hear the keys on`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        page.press("7")
        failOnClose = true
        val expected = Triple(true, null, "r1")

        // Do
        val failed = runCatching { table.finishEditor() }.isFailure
        page.press("ArrowDown")
        val actual = Triple(failed, table.editing, table.current)

        // Check
        assertEquals<Triple<Boolean, MtCell<String>?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the text of the closed cell is corrected before a frame EXPECT the next cell left as it is`() {
        // Prepare
        show()
        edit("r0", "name", typed = "обд")
        val expected = listOf("name r0 обд") to "name 1"

        // Do
        send(Key.Enter)
        table.hear(TextFieldValue("обед", TextRange(4)))
        frames()
        val actual = writes.toList() to fieldText()

        // Check
        assertEquals<Pair<List<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN sixteen amounts come without a frame EXPECT each written once to its own row`() {
        // Prepare
        val page = paged()
        show()
        edit("r0", "sum")
        page.enterField()
        val expected = List(16) { "sum r$it ${15_000 + it * 977}" }

        // Do
        repeat(16) { index -> page.press(*"${15_000 + index * 977}".map { it.toString() }.toTypedArray(), "Enter") }
        val actual = writes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter leads from cell to cell EXPECT the field to keep the focus`() {
        // Prepare
        show()
        edit("r0", "sum")
        val expected = List(3) { true to false }

        // Do
        val actual = List(3) {
            sendAtOnce("7⏎")
            (table.field.focused to table.field.awaited).also { frames() }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the caller finishes the cell EXPECT it written and closed at once`() {
        // Prepare
        show()
        edit("r0", "sum", typed = "42")
        val expected = Triple(listOf("sum r0 42"), null, listOf("r0 Written 42"))

        // Do
        table.finishEditor()
        val actual = Triple(writes.toList(), table.editing, closes.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another cell is opened over a text that is not accepted EXPECT it told as not written`() {
        // Prepare
        accepts = false
        show()
        edit("r0", "sum", typed = "x")
        press(Key.Enter)
        val expected = MtCell("r3", "sum") to listOf("r0 NotWritten x")

        // Do
        edit("r3", "sum")
        val actual = table.editing to closes.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the state is made with marks EXPECT them there before any row and no row current`() {
        // Prepare
        rows = emptyList()
        marks = setOf("r1", "r3")
        val atOnce = mutableListOf<Set<String>>()
        onState = { atOnce += it.marked }
        val expected = Triple(listOf(setOf("r1", "r3")), null, emptyList<String>())

        // Do
        show()
        val actual = Triple(atOnce.toList(), table.current, currents.toList())

        // Check
        assertEquals<Triple<List<Set<String>>, String?, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN the rows come after an empty list EXPECT the given marks kept`() {
        // Prepare
        val loaded = rows
        rows = emptyList()
        marks = setOf("r1", "r3")
        show()
        val expected = setOf("r1", "r3")

        // Do
        rows = loaded
        frames()
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first rows come without a marked one EXPECT its mark dropped`() {
        // Prepare
        val loaded = rows
        rows = emptyList()
        marks = setOf("r1", "gone")
        show()
        val expected = setOf("r1")

        // Do
        rows = loaded
        frames()
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the list empties after its rows were shown EXPECT the given marks dropped`() {
        // Prepare
        val loaded = rows
        marks = setOf("r1", "r3")
        show()
        val expected = emptySet<String>()

        // Do
        rows = emptyList()
        frames()
        rows = loaded
        frames()
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the state is made anew with the marks of the old one EXPECT the same rows marked`() {
        // Prepare
        show()
        click(at(1), ctrl = true)
        click(at(3), ctrl = true)
        val old = table
        val expected = setOf("r1", "r3") to true

        // Do
        marks = table.marked
        visit++
        frames()
        val actual = table.marked to (table !== old)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a range is made with Shift after the marks were given EXPECT it added to them`() {
        // Prepare
        marks = setOf("r5")
        show()
        val expected = setOf("r5", "r0", "r1")

        // Do
        click(at(0), shift = true)
        click(at(3), shift = true)
        click(at(1), shift = true)
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the state is made without marks EXPECT nothing marked and marks dropped with their rows`() {
        // Prepare
        val atOnce = mutableListOf<Set<String>>()
        onState = { atOnce += it.marked }
        show()
        click(at(0), ctrl = true)
        click(at(1), ctrl = true)
        val expected = listOf(emptySet<String>()) to setOf("r0")

        // Do
        rows = rows.filter { it.id != "r1" }
        frames()
        val actual = atOnce.toList() to table.marked

        // Check
        assertEquals(expected, actual)
    }

    private fun tap(position: Offset) {
        pointer(PointerEventType.Press, position, pointer = PointerType.Touch)
        pointer(PointerEventType.Release, position, pointer = PointerType.Touch)
        frames()
    }

    @Test
    fun `WHEN a finger taps within 44 dp around a check box EXPECT the row marked and beyond them a click`() {
        // Prepare
        show()
        val expected = setOf("r0", "r1") to listOf("Click r3 name")

        // Do
        tap(at(0).copy(x = 1f))
        tap(at(1).copy(x = 43f))
        tap(at(3).copy(x = 45f))
        val actual = table.marked to hits.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the mouse clicks next to the column of check boxes EXPECT a click and no mark`() {
        // Prepare
        show()
        val expected = emptySet<String>() to listOf("Click r1 name")

        // Do
        click(at(1).copy(x = 43f))
        val actual = table.marked to hits.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a finger taps within 44 dp around the check box of the header EXPECT every row marked and unmarked`() {
        // Prepare
        rows = rows.take(2)
        show()
        val expected = listOf(setOf("r0", "r1"), emptySet())

        // Do
        val actual = listOf(1f, 43f).map {
            tap(Offset(it, 15f))
            table.marked
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the mouse clicks next to the check box of the header EXPECT nothing marked`() {
        // Prepare
        show()
        val expected = emptySet<String>()

        // Do
        click(Offset(38f, 15f))
        val actual = table.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row comes above the first one with the list at its start EXPECT the new row in view`() {
        // Prepare
        show()
        val expected = 0f

        // Do
        rows = listOf(Item("new", "new", "1")) + rows
        frames()
        val actual = table.scrollPx()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row comes above the first one with the last row in view open EXPECT its field still in view`() {
        // Prepare
        show()
        edit("r6", "sum")
        val slot = table.view.slots.last()
        val expected = 0f to true

        // Do
        val before = table.scrollPx()
        rows = listOf(Item("new", "new", "1")) + rows
        frames()
        val actual = before to (table.cellRect(7, slot).bottom <= table.list.layoutInfo.viewportSize.height)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row comes above the first one with the list scrolled EXPECT the rows in view not to move`() {
        // Prepare
        show()
        table.list.requestScrollToItem(5, 10)
        frames()
        val expected = 6 * 36f + 10f

        // Do
        rows = listOf(Item("new", "new", "1")) + rows
        frames()
        val actual = table.scrollPx()

        // Check
        assertEquals(expected, actual)
    }
}
