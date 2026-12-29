package app.moneta.core.designsystem.table

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.FakeElement
import app.moneta.core.designsystem.component.FakePage
import app.moneta.core.designsystem.component.KeyOwners
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.PageInput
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
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val KIND = "check"
private const val DATE = "date"
private const val PAYEE = "payee"
private const val AMOUNT = "amount"
private const val ACTION = "Долг…"
private val order = listOf(KIND, DATE, PAYEE, AMOUNT)
private val kinds = listOf("Расход", "Доход", "Перевод", ACTION)
private val payees = listOf("Кофейня", "Аптека", "Новая кофейня")
private val blank = mapOf(KIND to "Расход", DATE to "24.12", PAYEE to "", AMOUNT to "")
private val dates = Regex("""\d{1,2}\.\d{1,2}""")

private fun accepts(field: String, text: String): Boolean = when (field) {
    DATE -> dates.matches(text)
    AMOUNT -> text.isEmpty() || text.all { it.isDigit() }
    KIND -> text in kinds
    else -> true
}

@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class EntryLineTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val draft = mutableStateMapOf<String, String>().apply { putAll(blank) }
    private val saved = mutableListOf<String>()
    private val cells = mutableListOf<String>()
    private val passed = mutableListOf<MtShortcut>()
    private val closes = mutableListOf<String>()
    private var escapes = 0
    private var actions = 0

    /** Enter with everything filled leaves the line, as for a form. */
    private var toForm = false

    /** The list of the payee waits to be asked for. */
    private var quiet by mutableStateOf(false)
    private var sections by mutableStateOf(true)
    private var shownLine by mutableStateOf(false)
    private var rows by mutableStateOf(listOf("r0", "r1", "r2"))
    private var narrow by mutableStateOf(false)
    private var menu by mutableStateOf(false)
    private val chosen = mutableListOf<String>()
    private lateinit var table: MtTableState<String>
    private lateinit var state: MtLineState
    private val outside = FocusRequester()
    private lateinit var focus: FocusManager
    private var outsideText by mutableStateOf(TextFieldValue())
    private var scene: ImageComposeScene? = null
    private val dispatcher = StandardTestDispatcher()
    private var time = 0L

    private fun commit(field: String, text: String): Boolean {
        if (!accepts(field, text)) return false
        draft[field] = text
        return true
    }

    private fun enter(): String? = when {
        draft.getValue(AMOUNT).isEmpty() -> AMOUNT
        toForm -> null
        else -> {
            saved += order.joinToString(" ") { draft.getValue(it) }
            draft[PAYEE] = ""
            draft[AMOUNT] = ""
            if (draft[KIND] == "Перевод") AMOUNT else PAYEE
        }
    }

    private fun hide() {
        if (!state.finish()) state.close()
        shownLine = false
    }

    private fun openLine() {
        shownLine = true
        state.open(PAYEE)
    }

    private fun line(withDate: Boolean): MtEntryLine {
        fun field(key: String, end: Boolean = false, options: ((String) -> List<MtMenuEntry>)? = null, free: Boolean = false) = MtLineField(
            key,
            edit = {
                MtCellEdit(draft.getValue(key), key, { commit(key, it) }, end = end, onClose = { outcome, text -> closes += "$key $outcome $text" })
            },
            options = options, free = free, quiet = quiet && key == PAYEE,
            enabled = { key != PAYEE || draft[KIND] != "Перевод" },
            isAction = { it.text == ACTION },
        ) { text(draft.getValue(key)) }
        return MtEntryLine(
            state,
            listOfNotNull(
                field(KIND, options = {
                    kinds.map { kind ->
                        MtMenuEntry.Item(kind, selected = kind == draft[KIND]) {
                            if (kind == ACTION) {
                                actions++
                                hide()
                            } else {
                                draft[KIND] = kind
                            }
                        }
                    }
                }),
                if (withDate) field(DATE) else null,
                field(PAYEE, options = { payees.map { name -> MtMenuEntry.Item(name) { draft[PAYEE] = name } } }, free = true),
                field(AMOUNT, end = true),
            ),
            onEnter = ::enter,
            onEscape = {
                escapes++
                hide()
            },
            hasText = { draft.getValue(PAYEE).isNotEmpty() || draft.getValue(AMOUNT).isNotEmpty() },
        )
    }

    private fun show() {
        val scene = ImageComposeScene(700, 360, Density(1f), dispatcher) {
            CompositionLocalProvider(LocalTouchInput provides false) {
                MonetaTheme {
                    MtShortcutRoot {
                        focus = LocalFocusManager.current
                        if (sections) {
                            table = rememberMtTableState()
                            state = rememberMtLineState(table)
                            MtShortcuts { shortcut ->
                                if (shortcut == MtShortcut(Key.N)) openLine() else passed += shortcut
                                true
                            }
                            val columns = listOfNotNull(
                                mtCheckColumn<String>(MonetaTheme.colors.primary),
                                if (narrow) null else MtTableColumn(DATE, "Дата", 60.dp) { text("1.12") },
                                MtTableColumn(PAYEE, "Кому", 200.dp) { text(it) },
                                MtTableColumn(AMOUNT, "Сумма", 120.dp, end = true, edit = { row -> MtCellEdit("100", "cell", { cells += "$row $it"; true }, end = true) }) { text("100") },
                            )
                            val line = remember(narrow, quiet) { line(!narrow) }
                            SideEffect { state.bind(line) }
                            Column {
                                MtTable(
                                    rows, { it }, columns, table, { it }, Modifier.height(300.dp),
                                    onHit = { if (it.gesture == MtTableGesture.DoubleClick) table.edit(it.key, AMOUNT) },
                                    line = line.takeIf { shownLine },
                                )
                                Box(Modifier.size(200.dp, 40.dp)) {
                                    BasicTextField(outsideText, { outsideText = it }, Modifier.size(200.dp, 40.dp).focusRequester(outside))
                                }
                                if (menu) MtAnchoredMenu(Rect(10f, 10f, 100f, 40f), listOf("Еда", "Книги").map { MtMenuEntry.Item(it) { chosen += it } }, { menu = false }, searchHint = "menu")
                            }
                        }
                    }
                }
            }
        }
        this.scene = scene
        frames()
    }

    private fun paged(): FakePage {
        val page = FakePage()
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
        show()
        table.focus()
        frames()
        return page
    }

    @AfterTest
    fun close() {
        scene?.close()
        keyPage = platformKeyPage()
    }

    private fun frame() {
        dispatcher.scheduler.runCurrent()
        time += 16_000_000L
        scene?.render(time)
    }

    private fun frames() = repeat(8) { frame() }

    private fun FakePage.type(text: String) = text.forEach { press(PageKey(it.toString())) }

    private val keyN = PageKey("т", "KeyN")
    private val undo = PageKey("z", "KeyZ", ctrl = true)
    private val undoShortcut = MtShortcut(Key.Z, command = true)
    private val backTab = PageKey("Tab", "Tab", shift = true)

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene!!.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun described(prefix: String): Offset = nodes().first { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == prefix || it.startsWith("$prefix:") }
    }.boundsInWindow.center

    private fun option(text: String): Offset =
        nodes().last { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }.boundsInWindow.center

    private fun click(at: Offset) {
        listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release).forEach { type ->
            scene!!.sendPointerEvent(
                type, at, timeMillis = time / 1_000_000,
                buttons = PointerButtons(isPrimaryPressed = type == PointerEventType.Press),
                button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
            )
        }
    }

    private fun rowAt(index: Int) = Offset(620f, table.view.origin.y + index * 36f + 18f)

    private fun text(): String? = state.input.open?.value?.text

    @Test
    fun `WHEN payee, Enter, amount, Enter follow N with no frame EXPECT every operation whole`() {
        // Prepare
        val page = paged()
        val expected = List(20) { "Расход 24.12 к$it ${100 + it}" }

        // Do
        page.press(keyN)
        repeat(20) {
            page.type("к$it")
            page.press("Enter")
            page.type("${100 + it}")
            page.press("Enter")
        }
        frames()
        val actual = saved.toList()

        // Check
        assertEquals<List<String>>(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed twice at once EXPECT one operation and the cursor in the amount`() {
        // Prepare
        val page = paged()
        val expected = listOf("Расход 24.12 к 5") to AMOUNT

        // Do
        page.press(keyN)
        page.type("к")
        page.press("Enter", "5", "Enter", "Enter")
        val actual = saved.toList() to state.open

        // Check
        assertEquals<Pair<List<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN Tab goes round EXPECT every field in its turn, the disabled one passed and nothing saved`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = listOf(AMOUNT, KIND, DATE, PAYEE, DATE, KIND, AMOUNT, DATE, KIND) to emptyList<String>()

        // Do
        val stops = mutableListOf<String?>()
        repeat(4) {
            page.press("Tab")
            stops += state.open
        }
        repeat(3) {
            page.press(backTab)
            stops += state.open
        }
        page.press("Tab")
        page.type("Пер")
        page.press("Tab")
        page.press("Tab", "Tab")
        page.press(backTab)
        page.press(backTab)
        stops += state.open
        page.press(backTab)
        stops += state.open
        val actual = stops.toList() to saved.toList()

        // Check
        assertEquals<Pair<List<String?>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN the text is not accepted EXPECT the field kept with a red frame and the next keys in it`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        val expected = listOf<Any?>(DATE, true, false, "3.1", AMOUNT)

        // Do
        page.press("3", "Enter")
        val kept = listOf<Any?>(state.open, state.isRejected)
        page.press(".", "1")
        val typed = listOf<Any?>(state.isRejected, text())
        page.press("Enter")
        val actual = kept + typed + state.open

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an unchanged field is left EXPECT it told to the caller`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = listOf("payee Written ", "amount Written ", "check Written Расход")

        // Do
        page.press("Tab", "Tab", "Tab")
        val actual = closes.toList()

        // Check
        assertEquals<List<String>>(expected, actual)
    }

    @Test
    fun `WHEN a part of a known name is typed EXPECT it as it is, and the known one only by the arrow`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = listOf("Коф", "Кофейня")

        // Do
        page.type("Коф")
        page.press("Enter")
        val typed = draft[PAYEE]
        page.press(backTab)
        page.type("Коф")
        page.press("ArrowDown", "Enter")
        val actual = listOf(typed, draft[PAYEE])

        // Check
        assertEquals<List<String?>>(expected, actual)
    }

    @Test
    fun `WHEN arrows are pressed without a list EXPECT the rows of the table left alone`() {
        // Prepare
        val page = paged()
        table.select("r1")
        page.press(keyN)
        page.press("Tab")
        val expected = listOf<Any?>("r1", AMOUNT, "7")

        // Do
        page.press("ArrowDown", "7", "ArrowUp")
        val actual = listOf<Any?>(table.current, state.open, text())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a search matches nothing EXPECT the field kept`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        page.press(backTab)
        val expected = listOf<Any?>(KIND, true, "Расход")

        // Do
        page.type("щщ")
        page.press("Tab")
        val actual = listOf<Any?>(state.open, state.isRejected, draft[KIND])

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the best match is an action EXPECT it done by Enter and not by leaving`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        page.press(backTab)
        val expected = listOf(0, 1)

        // Do
        page.type("Дол")
        page.press("Escape")
        val left = actions
        page.press(keyN)
        page.press(backTab)
        page.press(backTab)
        page.type("Дол")
        page.press("Enter")
        val actual = listOf(left, actions)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed EXPECT the text kept by the caller, the table with the keys and the digits taken from the shell`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = listOf<Any?>("Кофе", false, "r1", emptyList<MtShortcut>())

        // Do
        page.type("Кофе")
        page.press("Escape", "ArrowDown", "ArrowDown", "5")
        val actual = listOf<Any?>(draft[PAYEE], shownLine, table.current, passed.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc meets a text that is not accepted EXPECT it told as not written`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        closes.clear()
        val expected = listOf("date NotWritten 99") to "24.12"

        // Do
        page.press("9", "9", "Escape")
        val actual = closes.toList() to draft[DATE]

        // Check
        assertEquals<Pair<List<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN lines are pasted EXPECT a space in a text and a refusal in an amount`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = listOf<Any?>("Кофе с собой", AMOUNT, true, "")

        // Do
        page.paste("Кофе\nс собой\n")
        page.press("Tab")
        page.paste("10\n20")
        page.press("Enter")
        val actual = listOf<Any?>(draft[PAYEE], state.open, state.isRejected, draft[AMOUNT])

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z is pressed EXPECT the text first, nothing while the line is unsaved and the shell for an empty one`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = listOf(0 to "", 0 to "", 1 to "")

        // Do
        page.type("Кофе")
        page.press("Enter")
        page.type("15")
        page.press(undo)
        val own = passed.size to text()
        page.press(undo)
        val swallowed = passed.size to text()
        page.type("15")
        page.press("Enter")
        page.press(undo)
        val actual = listOf(own, swallowed, passed.count { it == undoShortcut } to text())

        // Check
        assertEquals<List<Pair<Int, String?>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z goes to the shell EXPECT the field open and hearing the keys`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = Triple(PAYEE, "к", 1)

        // Do
        page.press(undo)
        page.type("к")
        val actual = Triple(state.open, text(), passed.size)

        // Check
        assertEquals<Triple<String?, String?, Int>>(expected, actual)
    }

    @Test
    fun `WHEN an item is clicked EXPECT it taken and the next field open`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("коф")
        frames()
        val expected = Triple("Новая кофейня", AMOUNT, "7")

        // Do
        click(option("Новая кофейня"))
        page.press("7")
        val actual = Triple(draft[PAYEE], state.open, text())

        // Check
        assertEquals<Triple<String?, String?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN another field is clicked twice EXPECT the first written and the second typed over whole`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("Кофе")
        frames()
        val expected = listOf<Any?>("Кофе", DATE, "5")

        // Do
        val date = described(DATE)
        click(date)
        frames()
        click(date)
        frames()
        page.press("5")
        val actual = listOf<Any?>(draft[PAYEE], state.open, text())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row of the table is clicked EXPECT the field written, the line there and the keys for the table`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("Кофе")
        frames()
        val expected = listOf<Any?>("Кофе", null, true, "r1")

        // Do
        click(rowAt(0))
        page.press("ArrowDown")
        val actual = listOf<Any?>(draft[PAYEE], state.open, shownLine, table.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a cell opens over the line EXPECT the text of each in its place`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("Кофе")
        frames()
        val expected = listOf<Any?>("Кофе", null, listOf("r1 55"), null)

        // Do
        table.edit("r1", AMOUNT)
        page.type("55")
        frames()
        page.press("Enter")
        table.closeEditor()
        frames()
        val actual = listOf<Any?>(draft[PAYEE], state.open, cells.toList(), table.editing)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line opens over a cell EXPECT the cell written and the keys for the line`() {
        // Prepare
        val page = paged()
        table.edit("r1", AMOUNT)
        page.type("55")
        val expected = listOf<Any?>(listOf("r1 55"), null, "Кофе")

        // Do
        openLine()
        page.type("Кофе")
        frames()
        val actual = listOf<Any?>(cells.toList(), table.editing, text())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a menu opens and closes over the line EXPECT the keys for the menu and then for the line`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("К")
        frames()
        val expected = listOf<Any?>(listOf("Книги"), "Кофе")

        // Do
        mtLayerOpening()
        menu = true
        page.type("Кни")
        frame()
        page.press("Enter")
        // The focus was in the menu, and the field has been left with what was typed.
        frames()
        openLine()
        page.type("Кофе")
        val actual = listOf<Any?>(chosen.toList(), text())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section leaves the screen EXPECT the text kept and nobody hearing the keys`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("Кофе")
        frames()
        val expected = listOf<Any?>("Кофе", null, false, 0)

        // Do
        sections = false
        frames()
        val actual = listOf<Any?>(draft[PAYEE], KeyOwners.base, page.press(PageKey("1")), page.listening)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another field takes the focus EXPECT the text kept and the keys not for the line`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.type("Кофе")
        frames()
        val expected = listOf<Any?>("Кофе", null, false)

        // Do
        outside.requestFocus()
        val taken = page.press(PageKey("1"))
        val actual = listOf<Any?>(draft[PAYEE], state.open, taken)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text that is not accepted loses the focus EXPECT the keys for it until somebody else has the focus`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        page.type("31")
        frames()
        val expected = listOf<Any?>(DATE, "31.", false, "31.", "31.1")

        // Do
        focus.clearFocus()
        frames()
        val open = state.open
        page.press(".")
        val typed = text()
        outside.requestFocus()
        frames()
        val taken = page.press(PageKey("9"))
        val kept = text()
        openLine()
        page.press("1")
        val actual = listOf(open, typed, taken, kept, text())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section leaves with a text that is not accepted EXPECT it told and nobody hearing the keys`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        page.type("99")
        frames()
        closes.clear()
        val expected = listOf<Any?>(listOf("date NotWritten 99"), null, null)

        // Do
        sections = false
        frames()
        val actual = listOf<Any?>(closes.toList(), state.open, KeyOwners.base)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter leads to a form EXPECT the line closed and the digits after it taken from the shell`() {
        // Prepare
        toForm = true
        val page = paged()
        page.press(keyN)
        val expected = listOf<Any?>(null, "к", "5", emptyList<MtShortcut>())

        // Do
        page.press("к", "Enter", "5", "Enter", "1")
        val actual = listOf<Any?>(state.open, draft[PAYEE], draft[AMOUNT], passed.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the column of the open field goes away EXPECT the text kept and the field closed`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        page.press(backTab)
        page.type("1.12")
        frames()
        val expected = "1.12" to null

        // Do
        narrow = true
        frames()
        val actual = draft[DATE] to state.open

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table has no rows EXPECT the line working and staying as the first one comes`() {
        // Prepare
        rows = emptyList()
        val page = paged()
        page.press(keyN)
        val expected = listOf("Расход 24.12 к 5") to "ю"

        // Do
        page.press("к", "Enter", "5", "Enter")
        frames()
        rows = listOf("r0")
        page.press("ю")
        frames()
        val actual = saved.toList() to text()

        // Check
        assertEquals<Pair<List<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN an input method types and Enter follows EXPECT its word in the field it was meant for`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        frames()
        val expected = Triple("Кофе", AMOUNT, "5")

        // Do
        page.compose()
        state.hear(TextFieldValue("Кофе", TextRange(4), TextRange(0, 4)))
        page.press("Enter", "5")
        repeat(3) { page.frame() }
        val actual = Triple(draft[PAYEE], state.open, text())

        // Check
        assertEquals<Triple<String?, String?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the field echoes a character taken from the page EXPECT it once`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        frames()
        val expected = "к"

        // Do
        page.press("к")
        state.hear(TextFieldValue("к", TextRange(1)))
        val actual = text()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an on-screen keyboard types without keys EXPECT its characters`() {
        // Prepare
        val page = paged()
        page.press(keyN)
        val expected = "Кo"

        // Do
        page.input(PageInput("insertText", "К"))
        page.input(PageInput("insertText", "o"))
        val actual = text()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keys come through the focus EXPECT the line filled and saved as well`() {
        // Prepare
        show()
        table.focus()
        frames()
        fun send(key: Key, code: Int = 0) {
            scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, codePoint = code))
            scene!!.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, codePoint = code))
        }
        val expected = listOf("Расход 24.12 Кофейня 7") to PAYEE

        // Do
        send(Key.N, 'n'.code)
        frame()
        send(Key.DirectionDown)
        send(Key.Enter)
        state.hear(TextFieldValue("7", TextRange(1)))
        frames()
        send(Key.Enter)
        val actual = saved.toList() to state.open

        // Check
        assertEquals<Pair<List<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN Esc comes through the focus EXPECT its release not to go back`() {
        // Prepare
        show()
        openLine()
        frames()
        val expected = Triple(true, true, 1)

        // Do
        val down = scene!!.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown))
        val up = scene!!.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyUp))
        val actual = Triple(down, up, escapes)

        // Check
        assertEquals(expected, actual)
    }

    /** Everything a person does in the line, in any order and with a frame anywhere: the same as [Paper] says. */
    @Test
    fun `WHEN keys and clicks come in any order EXPECT everything where a person sees it`() {
        // Prepare
        val page = paged()

        // Do
        repeat(500) { seed ->
            val random = Random(seed)
            hide()
            quiet = seed % 2 == 1
            frames()
            draft.putAll(blank)
            listOf(saved, cells).forEach { it.clear() }
            passed.clear()
            table.focus()
            table.select("r1")
            frames()
            val paper = Paper(quiet)
            val done = mutableListOf<String>()
            repeat(random.nextInt(4, 40)) {
                val step = paper.next(random)
                done += step
                when {
                    step == "N" -> page.press(keyN)
                    step == "undo" -> page.press(undo)
                    step == "back" -> page.press(backTab)
                    step.startsWith("click ") -> {
                        frames()
                        click(if (step == "click row") rowAt(1) else described(step.substringAfter(' ')))
                        // The next click is not the second of a double one.
                        time += 1_000_000_000L
                    }
                    else -> page.press(step)
                }
                page.isHeard = random.nextInt(4) == 0
                page.active = if (random.nextBoolean()) null else FakeElement("echo", TextRange(0, 4))
                if (random.nextInt(3) == 0) {
                    page.frame()
                    frame()
                }
            }

            // Check
            val where = "seed $seed: $done"
            assertEquals(paper.saved, saved.toList(), where)
            assertEquals(paper.draft.toMap(), draft.toMap(), where)
            assertEquals(paper.open to paper.text, state.open to text().orEmpty(), where)
            assertEquals(paper.undone to paper.row, passed.count { it == undoShortcut } to table.current, where)
            assertEquals(paper.undone, passed.size, where)
            assertEquals(emptyList(), cells.toList(), where)
        }
    }

    /** The line as a person has it in mind. */
    private class Paper(private val quiet: Boolean) {
        val draft = blank.toMutableMap()
        val saved = mutableListOf<String>()
        var undone = 0
        var row = "r1"
        var open: String? = null
        var text = ""
        private var shown = false

        /** A text that is not accepted is still there, but the keys are for the table. */
        private var away = false
        private val steps = mutableListOf<String>()
        private var typing: Boolean? = null
        private var untouched = true

        /** The digits are safe from the shell for a while once a field has closed. */
        private var closed = false
        private var cursor = -1
        private var chosen = false
        private var asked = false

        fun next(random: Random): String {
            val steps = when {
                away -> listOf("N", "ArrowUp", "ArrowDown", "click date", "click amount")
                open == null && shown -> listOf("N", "ArrowUp", "ArrowDown", "click date", "click amount")
                open == null -> listOf("N", "N", "ArrowUp", "ArrowDown") + if (closed) listOf("5") else emptyList()
                else -> listOf("к", "о", "ф", "д", "1", "2", "2", ".", "Backspace", "Enter", "Enter", "Tab", "back", "ArrowDown", "ArrowUp", "undo", "Escape", "click row", "click date", "click amount")
            }
            return steps.filterNot { it.startsWith("click ") && it.substringAfter(' ') == open }.random(random).also(::take)
        }

        private fun items(): List<String> {
            val all = when (open) {
                KIND -> kinds
                PAYEE -> if (listed) payees else return emptyList()
                else -> return emptyList()
            }
            return if (edited && text.isNotBlank()) all.filter { it.contains(text, ignoreCase = true) } else all
        }

        private val edited: Boolean get() = steps.isNotEmpty() || text != draft.getValue(open!!)

        private val listed: Boolean get() = !quiet || open != PAYEE || asked || edited && text.isNotBlank()

        private fun open(field: String) {
            asked = false
            open = field
            text = draft.getValue(field)
            steps.clear()
            typing = null
            untouched = true
            look()
        }

        private fun look() {
            chosen = false
            val items = items()
            cursor = when {
                !edited -> if (open == KIND) items.indexOf(text) else -1
                open == PAYEE || text.isBlank() -> -1
                else -> items.indexOfFirst { it.startsWith(text, ignoreCase = true) }.takeIf { it >= 0 } ?: if (items.isEmpty()) -1 else 0
            }
        }

        private fun put(next: String, typed: Boolean) {
            if (steps.isEmpty() || typing != typed) steps += text
            typing = typed
            text = next
            untouched = false
            look()
        }

        /** `false` — not accepted. */
        private fun leave(byKey: Boolean): Boolean {
            val field = open!!
            if (field == PAYEE && chosen || field == KIND && (chosen || edited && text.isNotBlank())) {
                val item = items().getOrNull(cursor) ?: return false
                if (item != ACTION) {
                    draft[field] = item
                } else if (byKey) {
                    shown = false
                    open = null
                    return false
                }
                return true
            }
            if (!accepts(field, text)) return false
            draft[field] = text
            return true
        }

        private fun step(delta: Int): String {
            var at = order.indexOf(open)
            do at = (at + delta).mod(order.size) while (order[at] == PAYEE && draft[KIND] == "Перевод")
            return order[at]
        }

        private fun take(step: String) {
            if (open == null || away && step.startsWith("Arrow")) return free(step)
            away = false
            when (step) {
                "Enter" -> if (leave(byKey = true)) {
                    if (draft.getValue(AMOUNT).isEmpty()) return open(AMOUNT)
                    saved += order.joinToString(" ") { draft.getValue(it) }
                    draft[PAYEE] = ""
                    draft[AMOUNT] = ""
                    open(if (draft[KIND] == "Перевод") AMOUNT else PAYEE)
                }
                "Tab", "back" -> if (leave(byKey = true)) open(step(if (step == "Tab") 1 else -1))
                "Escape" -> {
                    leave(byKey = false)
                    open = null
                    text = ""
                    shown = false
                }
                "click row" -> {
                    row = "r1"
                    if (leave(byKey = false)) {
                        open = null
                        text = ""
                    } else {
                        away = true
                    }
                }
                "N" -> if (leave(byKey = false)) open(PAYEE)
                "ArrowUp", "ArrowDown" -> {
                    if (step == "ArrowDown" && !listed) {
                        asked = true
                        return
                    }
                    if (step == "ArrowDown") asked = true
                    val size = items().size
                    if (size == 0) return
                    chosen = true
                    cursor = when {
                        cursor < 0 -> if (step == "ArrowDown") 0 else size - 1
                        else -> (cursor + if (step == "ArrowDown") 1 else -1).coerceIn(0, size - 1)
                    }
                }
                "undo" -> when {
                    text != draft.getValue(open!!) -> {
                        text = steps.removeLast()
                        typing = null
                        untouched = steps.isEmpty()
                        look()
                    }
                    draft.getValue(PAYEE).isEmpty() && draft.getValue(AMOUNT).isEmpty() -> undone++
                }
                "Backspace" -> put(if (untouched) "" else text.dropLast(1), typed = false)
                else -> if (step.startsWith("click ")) {
                    if (leave(byKey = false)) open(step.substringAfter(' '))
                } else {
                    put(if (untouched) step else text + step, typed = true)
                }
            }
            if (open == null) {
                text = ""
                closed = true
            }
        }

        private fun free(step: String) {
            when (step) {
                "N" -> {
                    shown = true
                    open(PAYEE)
                }
                "ArrowUp" -> row = "r${(row.drop(1).toInt() - 1).coerceAtLeast(0)}"
                "ArrowDown" -> row = "r${(row.drop(1).toInt() + 1).coerceAtMost(2)}"
                "click date", "click amount" -> open(step.substringAfter(' '))
            }
        }
    }
}
