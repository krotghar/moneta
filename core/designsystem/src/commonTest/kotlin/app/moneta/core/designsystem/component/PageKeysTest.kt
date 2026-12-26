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

    private fun capture(into: MutableList<EarlyKey> = heard): PageCapture =
        capturePageKeys({ it == shown.text }, { shown }, { into += it }).also { opened += it }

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
    fun `WHEN keys come before the field is on the page EXPECT them taken`() {
        // Prepare
        capture()
        val expected = texts("1", "2")

        // Do
        page.press("1")
        page.active = field
        page.press("2")
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another input has the focus and no key was pressed in the field EXPECT its keys left to it`() {
        // Prepare
        open()
        val expected = false to emptyList<EarlyKey>()

        // Do
        page.active = FakeElement("", TextRange(0))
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
        page.press(PageKey("z", "KeyZ", ctrl = true))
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
        page.press(PageKey("z", "KeyZ", ctrl = true))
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
        page.press(PageKey("z", "KeyZ", ctrl = true))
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
        page.press(PageKey("ArrowLeft", alt = true))
        val byKey = page.moveCursor()
        repeat(2) { page.frame() }
        val later = page.moveCursor()
        page.active = FakeElement("search", TextRange(0))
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
    fun `WHEN Ctrl+Z comes before the field is on the page EXPECT it taken whatever the layout`() {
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
    fun `WHEN Ctrl+Z comes to a field on the page EXPECT it left to the field`() {
        // Prepare
        open()
        val expected = false to emptyList<EarlyKey>()

        // Do
        val taken = page.press(PageKey("z", "KeyZ", ctrl = true))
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
