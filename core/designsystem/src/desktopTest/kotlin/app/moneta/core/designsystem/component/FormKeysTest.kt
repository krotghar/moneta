package app.moneta.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate

private const val SUM = "Сумма"
private const val RATE = "Ставка"
private const val DATE = "Дата"
private const val NOTE = "Комментарий"

/** The keys of a browser come faster than the frames: whatever is pressed is for the field the user is in by then. */
class FormKeysTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val today = LocalDate(2026, 12, 27)
    private val page = FakePage()
    private var before: KeyPage? = null
    private val log = mutableListOf<String>()

    /** What the screen shows of [stored]: with [lag] it is some milliseconds behind, as a state out of a flow. */
    private val seen = mutableStateMapOf<String, String>()
    private val stored = mutableStateMapOf<String, String>()
    private var lag = 0L
    private var dirty by mutableStateOf(false)
    private var kind by mutableStateOf("Карта")
    private var bank by mutableStateOf("ЦБ")
    private var inBudget by mutableStateOf(false)
    private var isOpen by mutableStateOf(true)
    private var hasIdleActions = false
    private var isPicky = false
    private var hasBareButton = false
    private var clearLabel: String? = null

    @BeforeTest
    fun setUp() {
        before = keyPage
        keyPage = page
    }

    @AfterTest
    fun tearDown() {
        keyPage = before
    }

    private fun screen(): TestScreen = TestScreen {
        LaunchedEffect(stored.toMap()) {
            if (lag > 0) delay(lag)
            seen.putAll(stored)
            dirty = stored.any { it.value.isNotEmpty() }
        }
        if (isOpen) {
            CompositionLocalProvider(LocalLeaveGuard provides remember { MtLeaveGuard() }) {
                val state = rememberMtFormState()
                MtCardForm(
                    "Кредит",
                    dirty,
                    onSave = { log += "save ${stored.toSortedMap()}" },
                    onClose = { log += "close" },
                    state = state,
                    idleActions = if (hasIdleActions) ({}) else null,
                ) {
                    MtTextFormField(SUM, seen[SUM].orEmpty(), { stored[SUM] = it }, Modifier.formField(state, SUM, first = true))
                    MtTextFormField(RATE, seen[RATE].orEmpty(), { stored[RATE] = if (isPicky) it.filter(Char::isDigit) else it })
                    if (hasBareButton) Box(Modifier.size(20.dp).clickable {})
                    MtMenuFormField("Банк", bank, listOf("Ардшин", "АКБА").map { name -> MtMenuEntry.Item(name) { bank = name } }, searchHint = "Найти")
                    MtChipsFormField("Тип", listOf("Вклад"), kind, { kind = it }, { it })
                    MtSwitchFormField("В бюджете", inBudget, { inBudget = it })
                    MtDateFormField(DATE, seen[DATE].orEmpty(), { text, _ -> stored[DATE] = text }, today, clearLabel = clearLabel)
                    MtTextFormField(NOTE, seen[NOTE].orEmpty(), { stored[NOTE] = it })
                }
            }
        }
    }

    private fun TestScreen.draw() {
        page.frame()
        frames()
    }

    /** Time without a frame. */
    private fun TestScreen.pass(millis: Long) {
        clock.scheduler.advanceTimeBy(millis)
        clock.scheduler.runCurrent()
    }

    private fun type(text: String) = text.forEach { page.press(it.toString()) }

    private fun TestScreen.settle() {
        repeat(4) { draw() }
        advance(1000)
        draw()
    }

    @Test
    fun `WHEN fields are filled with Tab and no frame EXPECT every key in its own field`() {
        // Prepare
        val expected = mapOf(SUM to "3000000", RATE to "14")

        // Do
        screen().use {
            it.draw()
            type("3000000")
            page.press("Tab")
            type("14")
            it.settle()
        }

        // Check
        assertEquals(expected, stored.toMap())
    }

    @Test
    fun `WHEN Shift Tab goes back with no frame EXPECT the text added to the field before`() {
        // Prepare
        val expected = mapOf(SUM to "15", RATE to "2")

        // Do
        screen().use {
            it.draw()
            type("1")
            page.press("Tab")
            type("2")
            page.press(PageKey("Tab", shift = true))
            type("5")
            it.settle()
        }

        // Check
        assertEquals(expected, stored.toMap())
    }

    @Test
    fun `WHEN a menu is opened searched and left with no frame EXPECT the choice and the next field typed`() {
        // Prepare
        val expected = listOf("АКБА", "Вклад", true, mapOf(SUM to "7", DATE to "24.12", NOTE to "ок"))

        // Do
        val actual = screen().use {
            it.draw()
            type("7")
            page.press("Tab", "Tab", "Enter")
            type("акб")
            page.press("Enter", "Tab", " ", "Tab", " ", "Tab")
            type("24.12")
            page.press("Tab", "Tab")
            type("ок")
            it.settle()
            listOf(bank, kind, inBudget, stored.filterValues(String::isNotEmpty))
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keys kept for a menu go back to a field typed just before EXPECT its text added to`() {
        // Prepare
        val expected = listOf("АКБА", mapOf(SUM to "70015"))

        // Do
        val actual = screen().use {
            it.draw()
            type("7001")
            page.press("Tab", "Tab", "Enter")
            type("акб")
            page.press("Enter")
            repeat(2) { page.press(PageKey("Tab", shift = true)) }
            type("5")
            it.settle()
            listOf(bank, stored.toMap())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN half a second passes between the keys with no frame EXPECT none of them lost`() {
        // Prepare
        val expected = mapOf(SUM to "123")

        // Do
        screen().use {
            it.draw()
            type("1")
            it.draw()
            it.pass(320)
            type("2")
            it.pass(400)
            type("3")
            it.settle()
        }

        // Check
        assertEquals(expected, stored.toMap())
    }

    @Test
    fun `WHEN a character is typed and erased with no frame EXPECT the form closed without a question`() {
        // Prepare
        val expected = listOf("close")

        // Do
        screen().use {
            it.draw()
            page.press("1", "Backspace")
            it.settle()
            page.press("Escape")
            it.draw()
        }

        // Check
        assertEquals(expected, log)
    }

    @Test
    fun `WHEN a date is cleared right after it was typed EXPECT the field empty for the next one`() {
        // Prepare
        clearLabel = "Без срока"
        val expected = mapOf(DATE to "5")

        // Do
        screen().use {
            it.draw()
            page.press("Tab", "Tab", "Tab", "Tab", "Tab")
            type("24.12")
            it.draw()
            page.press("Tab", " ")
            page.press(PageKey("Tab", shift = true))
            type("5")
            it.settle()
        }
        val actual = stored.filterValues(String::isNotEmpty)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Cmd Enter follows a menu with no frame EXPECT the choice and the text after it saved`() {
        // Prepare
        val expected = listOf("АКБА", listOf("save {$SUM=70215}"))

        // Do
        val actual = screen().use {
            page.isHeard = true
            page.toCompose = { key -> if (key.meta && key.key == "Enter") it.keyDownAtOnce(Key.Enter, command = true) }
            it.draw()
            type("7021")
            page.press("Tab", "Tab", "Enter")
            type("акб")
            page.press("Enter")
            repeat(2) { page.press(PageKey("Tab", shift = true)) }
            type("5")
            page.press(PageKey("Enter", "Enter", meta = true))
            it.settle()
            listOf(bank, log.toList())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Cmd Enter follows a choice at once EXPECT the form saved with it`() {
        // Prepare
        val expected = listOf("АКБА", listOf("save {$SUM=7}"))

        // Do
        val actual = screen().use {
            it.draw()
            page.press("7", "Tab", "Tab", "Enter")
            type("акб")
            page.press("Enter")
            page.press(PageKey("Enter", "Enter", meta = true))
            it.settle()
            listOf(bank, log.toList())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab passes a button that knows nothing of the form EXPECT the keys still in the hands of the form`() {
        // Prepare
        hasBareButton = true
        val expected = listOf(true, true, "АКБА", "45")

        // Do
        val actual = screen().use {
            it.draw()
            page.press("Tab", "Tab")
            it.draw()
            val taken = listOf(page.press(PageKey("Tab")), page.press(PageKey("Enter")))
            type("акб")
            page.press("Enter")
            page.press(PageKey("Tab", shift = true))
            page.press(PageKey("Tab", shift = true))
            type("45")
            it.settle()
            taken + bank + stored[RATE]
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter follows the last key with no frame EXPECT all of it saved`() {
        // Prepare
        hasIdleActions = true
        lag = 60
        val expected = listOf("save {$SUM=150000}")

        // Do
        screen().use {
            it.draw()
            type("150000")
            page.press("Enter")
            it.settle()
        }

        // Check
        assertEquals(expected, log)
    }

    /** The form opens while Enter is down; then it is pressed anew. How many times saved after each. */
    private fun heldOpening(ctrl: Boolean, before: () -> Unit = {}): Pair<Int, Int> = screen().use {
        fun enter(repeat: Boolean = false, down: Boolean = true) = page.press(PageKey("Enter", "Enter", ctrl = ctrl, repeat = repeat, down = down))
        log.clear()
        isOpen = false
        it.draw()
        enter()
        isOpen = true
        it.draw()
        before()
        repeat(5) { _ ->
            enter(repeat = true)
            it.draw()
        }
        val held = log.size
        enter(down = false)
        enter()
        it.settle()
        held to log.size
    }

    @Test
    fun `WHEN a held Enter repeats over a field that types no text EXPECT the page to keep the repeats`() {
        // Prepare
        val saved = mutableListOf<String>()
        val expected = listOf(true, true, false) to emptyList<String>()

        // Do
        val taken = TestScreen {
            val state = rememberMtFormState()
            MtCardForm("Долг", dirty = true, onSave = { saved += "save" }, onClose = {}, state = state) {
                Box(Modifier.formField(state, "amount", first = true).focusable().size(20.dp))
            }
        }.use {
            it.frames()
            listOf(
                page.press(PageKey("Enter", "Enter", repeat = true)),
                page.press(PageKey("Enter", "Enter", repeat = true)),
                // A press of its own goes on to Compose, which saves.
                page.press(PageKey("Enter", "Enter")),
            )
        }
        val actual = taken to saved.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form opens under a held Enter EXPECT it saved only once Enter is pressed anew`() {
        // Prepare
        val expected = List(3) { 0 to 1 }

        // Do
        val actual = listOf(
            heldOpening(ctrl = false),
            heldOpening(ctrl = true),
            heldOpening(ctrl = true) { repeat(3) { page.press("Tab") } },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the repeats of a held Enter wait for the field to hear something of its own EXPECT none of them saves`() {
        // Prepare
        val expected = 0 to 1

        // Do
        val actual = screen().use {
            it.draw()
            page.compose()
            repeat(3) { page.press(PageKey("Enter", "Enter", repeat = true)) }
            it.settle()
            val held = log.size
            page.press("Enter")
            it.settle()
            held to log.size
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is held as the question comes EXPECT it answered only once Enter is pressed anew`() {
        // Prepare
        val expected = 0 to 1

        // Do
        val actual = screen().use {
            it.draw()
            type("1")
            page.press("Escape")
            repeat(3) { page.press(PageKey("Enter", "Enter", repeat = true)) }
            val held = log.size
            page.press("Enter")
            it.settle()
            held to log.size
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Escape follows the first key with no frame EXPECT the question and nothing closed`() {
        // Prepare
        val expected = listOf(true, emptyList<String>())

        // Do
        val actual = screen().use {
            it.draw()
            type("1")
            page.press("Escape")
            it.draw()
            listOf(it.has("Есть несохранённые правки"), log.toList())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the caller refuses a character EXPECT it gone from the field`() {
        // Prepare
        isPicky = true
        val expected = mapOf(RATE to "36")

        // Do
        screen().use {
            it.draw()
            page.press("Tab")
            type("3a")
            it.settle()
            type("6")
            it.settle()
        }

        // Check
        assertEquals(expected, stored.toMap())
    }

    @Test
    fun `WHEN Cmd Z follows typing EXPECT the text back and the form open`() {
        // Prepare
        val expected = mapOf(SUM to "") to emptyList<String>()

        // Do
        screen().use {
            it.draw()
            type("150")
            page.press(PageKey("z", "KeyZ", meta = true))
            it.settle()
        }
        val actual = stored.toMap() to log.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form goes away EXPECT nobody listening to the page`() {
        // Prepare
        val expected = listOf(1, 0)

        // Do
        val actual = screen().use {
            it.draw()
            val with = page.listening
            isOpen = false
            it.draw()
            listOf(with, page.listening)
        }

        // Check
        assertEquals(expected, actual)
    }

    /** The result of a run of keys must not depend on where the frames fall, nor on how late the caller answers. */
    @Test
    fun `WHEN frames fall anywhere between the keys EXPECT the same form as with a frame after each`() {
        repeat(40) { seed ->
            // Prepare
            val random = Random(seed)
            hasBareButton = seed % 2 == 0
            // Inside the fields: beyond them Space presses «×» or «Сохранить».
            var place = 0
            val keys = List(40) {
                when (random.nextInt(12)) {
                    0, 1 -> if (place < 7) PageKey("Tab").also { place++ } else PageKey("8")
                    2 -> if (place > 0) PageKey("Tab", shift = true).also { place-- } else PageKey("9")
                    3 -> PageKey("Backspace")
                    4 -> PageKey("ArrowLeft")
                    5 -> PageKey(" ")
                    else -> PageKey(random.nextInt(10).toString())
                }
            }
            val expected = run(keys, 0) { true }

            // Do
            val actual = run(keys, random.nextLong(0, 120)) { random.nextInt(4) == 0 }

            // Check
            assertEquals(expected, actual, "seed $seed: ${keys.joinToString(" ") { if (it.shift) "S-Tab" else it.key }}")
        }
    }

    private fun run(keys: List<PageKey>, late: Long, hasFrame: () -> Boolean): List<Any> {
        stored.clear()
        seen.clear()
        kind = "Карта"
        bank = "ЦБ"
        inBudget = false
        lag = late
        return screen().use {
            it.draw()
            keys.forEach { key ->
                page.press(key)
                if (hasFrame()) it.draw()
            }
            it.settle()
            listOf(stored.filterValues(String::isNotEmpty).toSortedMap().toString(), kind, bank, inBudget)
        }
    }
}
