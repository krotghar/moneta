package app.moneta.core.designsystem.component

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PageKeysTest {
    private val page = FakePage().also { keyPage = it }
    private val heard = mutableListOf<EarlyKey>()
    private var shown = TextFieldValue("100", TextRange(0, 3))
    private val field = FakeElement("100", TextRange(0, 3))
    private val opened = mutableListOf<PageCapture>()

    /** The field has the focus, or is about to get it. */
    private var focused = true

    private fun capture(into: MutableList<EarlyKey> = heard): PageCapture =
        capturePageKeys({ focused }, { shown }, { into += it }).also { opened += it }

    /** The field is on the page and has the focus. */
    private fun open(): PageCapture = capture().also {
        page.active = field
        page.frame()
    }

    private fun texts(vararg text: String): List<EarlyKey> = text.map { EarlyKey.Text(it) }

    @AfterTest
    fun close() {
        opened.forEach { it.stop() }
        keyPage = platformKeyPage()
    }

    @Test
    fun `WHEN the capture stops EXPECT no listener left and no key taken`() {
        // Prepare
        val capture = open()
        val expected = Triple(1, 0, false)

        // Do
        val before = page.listening
        capture.stop()
        val actual = Triple(before, page.listening, page.press(PageKey("1")))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the input of the page still shows another text EXPECT the keys taken all the same`() {
        // Prepare
        capture()
        val expected = texts("1", "2", "3")

        // Do
        page.press("1")
        page.active = FakeElement("15110", TextRange(0, 5))
        page.press("2")
        page.active = field
        page.press("3")
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the field has lost the focus EXPECT the keys left to the page`() {
        // Prepare
        open()
        val expected = false to emptyList<EarlyKey>()

        // Do
        focused = false
        val taken = page.press(PageKey("е"))
        val actual = taken to heard.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another input gets the focus while the field opens EXPECT its keys left to it`() {
        // Prepare
        capture()
        val expected = false to emptyList<EarlyKey>()

        // Do
        page.active = FakeElement("search", TextRange(0))
        focused = false
        val taken = page.press(PageKey("е"))
        val actual = taken to heard.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a menu opens over an open field EXPECT the keys given to the menu until it closes`() {
        // Prepare
        open()
        val ofMenu = mutableListOf<EarlyKey>()
        val expected = texts("е") to texts("5")

        // Do
        // The focus is still in the field: a click does not take it, and the menu asks for it with the next frame.
        val menu = capture(ofMenu)
        page.press("е")
        menu.stop()
        page.press("5")
        val actual = ofMenu.toList() to heard.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN keys follow a combination EXPECT them after the frame the field hears it in`() {
        // Prepare
        open()
        val expected = Triple(emptyList<EarlyKey>(), emptyList<EarlyKey>(), texts("5", "6"))

        // Do
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5", "6")
        val atOnce = heard.toList()
        page.frame()
        val afterOne = heard.toList()
        page.frame()
        val actual = Triple(atOnce, afterOne, heard.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the field is about to close EXPECT the waiting keys at once and only once`() {
        // Prepare
        val capture = open()
        val expected = texts("5") + EarlyKey.Enter(shift = false) + texts("6")

        // Do
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5", "Enter", "6")
        capture.flush()
        repeat(3) { page.frame() }
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the capture stops with keys waiting EXPECT them dropped`() {
        // Prepare
        val capture = open()
        val expected = emptyList<EarlyKey>()

        // Do
        page.press(PageKey("c", "KeyC", ctrl = true))
        page.press("5")
        capture.stop()
        repeat(3) { page.frame() }
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows alternate with digits EXPECT all in the order pressed`() {
        // Prepare
        open()
        val left = EarlyKey.Edit(EditAction.Left)
        val expected = listOf(left, EarlyKey.Text("5"), left, EarlyKey.Text("6"))

        // Do
        page.press("ArrowLeft", "5", "ArrowLeft", "6")
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an input method is at work EXPECT its keys left to the page`() {
        // Prepare
        open()
        val keys = listOf(PageKey("Enter", keyCode = 229), PageKey("a", keyCode = 229), PageKey("a", composing = true))
        val expected = listOf(false, false, false) to emptyList<EarlyKey>()

        // Do
        val taken = keys.map { page.press(it) }
        val actual = taken to heard.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keyboard corrects a word it has selected itself EXPECT the input left to the page`() {
        // Prepare
        shown = TextFieldValue("кофн", TextRange(4))
        field.text = "кофн"
        field.selection = TextRange(4)
        open()
        val expected = Triple(true, false, texts("е"))

        // Do
        val typed = page.input(PageInput("insertText", "е"))
        field.selection = TextRange(0, 4)
        val corrected = page.input(PageInput("insertText", "кофе"))
        val actual = Triple(typed, corrected, heard.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text is typed without keydown over the selection of the field EXPECT it taken`() {
        // Prepare
        open()
        val expected = true to texts("15")

        // Do
        val taken = page.input(PageInput("insertText", "15"))
        val actual = taken to heard.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cells or lines are pasted EXPECT what parts them kept and nothing at the end`() {
        // Prepare
        open()
        val expected = texts("500\r\n300", "500\t300", "11000", "45 000", "1")

        // Do
        listOf("500\r\n300\n", "500\t300", "11000\n", "45 000").forEach { page.paste(it) }
        page.press("1")
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the cursor of the input moves EXPECT Compose to hear of it only after a key left to the field`() {
        // Prepare
        open()
        val expected = listOf(true, false, true, false)

        // Do
        page.press("1")
        val byText = page.moveCursor()
        page.press(PageKey("c", "KeyC", ctrl = true))
        val byKey = page.moveCursor()
        repeat(2) { page.frame() }
        val later = page.moveCursor()
        focused = false
        val ofOther = page.moveCursor()
        val actual = listOf(byText, byKey, later, ofOther)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Select all is pressed in another layout EXPECT it known by the key of its platform`() {
        // Prepare
        open()
        val all = EarlyKey.Edit(EditAction.SelectAll)
        val expected = Triple(true, false, listOf<EarlyKey>(all))

        // Do
        val ctrl = page.press(PageKey("ф", "KeyA", ctrl = true))
        val meta = page.press(PageKey("ф", "KeyA", meta = true))
        val actual = Triple(ctrl, meta, heard.toList())

        // Check
        assertEquals(expected, actual)
    }

    private fun heardOf(apple: Boolean, vararg keys: PageKey): List<EarlyKey> {
        val page = FakePage(isApple = apple).also { keyPage = it }
        val heard = mutableListOf<EarlyKey>()
        val capture = capture(heard)
        keys.forEach { page.press(it) }
        capture.stop()
        return heard
    }

    @Test
    fun `WHEN the cursor is moved by words or to an end EXPECT it known by the keys of its platform at once`() {
        // Prepare
        val apple = arrayOf(PageKey("ArrowLeft", meta = true), PageKey("ArrowRight", meta = true, shift = true), PageKey("ArrowLeft", alt = true), PageKey("Backspace", alt = true), PageKey("Backspace", meta = true))
        val other = arrayOf(PageKey("ArrowLeft", ctrl = true), PageKey("ArrowRight", ctrl = true, shift = true), PageKey("Backspace", ctrl = true))
        val expected = listOf(
            EarlyKey.Edit(EditAction.Home), EarlyKey.Edit(EditAction.End, shift = true), EarlyKey.Edit(EditAction.WordLeft),
            EarlyKey.Edit(EditAction.EraseWord), EarlyKey.Edit(EditAction.EraseToStart),
        ) to listOf(EarlyKey.Edit(EditAction.WordLeft), EarlyKey.Edit(EditAction.WordRight, shift = true), EarlyKey.Edit(EditAction.EraseWord))

        // Do
        val actual = heardOf(apple = true, *apple) to heardOf(apple = false, *other)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN keys are held EXPECT them pressed again in their turn once the input has left the page`() {
        // Prepare
        val sent = mutableListOf<String>()
        page.toCompose = { sent += it.key }
        page.active = field
        var ready = false
        val expected = Triple(listOf(true, true, false), emptyList<String>(), listOf("ArrowUp", "7"))

        // Do
        holdPageKeys(isWanted = { true }, isReady = { ready })
        // The last one is the browser's.
        val taken = listOf(PageKey("ArrowUp"), PageKey("7"), PageKey("r", "KeyR", ctrl = true)).map { page.press(it) }
        page.frame()
        ready = true
        page.frame()
        val early = sent.toList()
        page.active = null
        page.frame()
        val actual = Triple(taken, early, sent.toList())

        // Check
        assertEquals(expected, actual)
        assertEquals(0, page.listening)
    }

    @Test
    fun `WHEN the focus goes elsewhere while keys are held EXPECT the next ones left to the page`() {
        // Prepare
        page.active = field
        var wanted = true
        val expected = true to false

        // Do
        holdPageKeys(isWanted = { wanted })
        val before = page.press(PageKey("7"))
        wanted = false
        val actual = before to page.press(PageKey("e"))
        page.frame()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z or Cmd+Z is pressed on any platform EXPECT it known at once`() {
        // Prepare
        val both = arrayOf(PageKey("z", "KeyZ", ctrl = true), PageKey("z", "KeyZ", meta = true))
        val expected = List(4) { EarlyKey.Undo }

        // Do
        val actual = heardOf(apple = true, *both) + heardOf(apple = false, *both)

        // Check
        assertEquals<List<EarlyKey>>(expected, actual)
    }

    @Test
    fun `WHEN a modifier is pressed alone EXPECT the keys after it not to wait`() {
        // Prepare
        open()
        val expected = texts("+")

        // Do
        page.press(PageKey("Shift", shift = true))
        page.press(PageKey("+", "Equal", shift = true))
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z is pressed EXPECT it taken whatever the layout`() {
        // Prepare
        capture()
        val expected = listOf(true, true) to listOf<EarlyKey>(EarlyKey.Undo, EarlyKey.Undo)

        // Do
        val taken = listOf(
            page.press(PageKey("z", "KeyZ", ctrl = true)),
            page.press(PageKey("\u044F", "KeyZ", ctrl = true)),
        )
        val actual = taken to heard.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Shift+Z comes before the field is on the page EXPECT it left to the page`() {
        // Prepare
        capture()
        val expected = false to emptyList<EarlyKey>()

        // Do
        val taken = page.press(PageKey("Z", "KeyZ", ctrl = true, shift = true))
        val actual = taken to heard.toList()

        // Check
        assertEquals(expected, actual)
    }
}
