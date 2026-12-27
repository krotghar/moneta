package app.moneta.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals

private const val RELOAD = "обновление"

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenRecoveryTest {
    private class Page(private val visible: CompletableDeferred<Unit>) : LostScreenPage {
        val seen = mutableListOf<String>()
        override suspend fun awaitVisible() = visible.await()
        override fun say(text: String, offerReload: Boolean) {
            if (offerReload && seen.lastOrNull() != text) seen += text
        }

        override fun reload() {
            seen += RELOAD
        }
    }

    /** What the page shows with a button, or its reload. [sends] — how many edits are left after each attempt or look. */
    private fun seen(
        form: Boolean = false,
        field: Boolean = false,
        lastReload: Long? = null,
        left: (Int) -> Long = { 0 },
        visible: CompletableDeferred<Unit> = CompletableDeferred(Unit),
    ): List<String> {
        val page = Page(visible)
        runTest {
            var looks = 0
            val work = OpenWork().apply {
                isFormTyped = { form && !closed }
                isFieldTyped = { field && !closed }
            }
            val recovery = ScreenRecovery(work, page, send = {}, unsent = { left(looks++) }, now = { 100_000 }, lastReload = lastReload)
            backgroundScope.launch { recovery.run() }
            advanceTimeBy(10_000)
            runCurrent()
        }
        return page.seen
    }

    @Test
    fun `WHEN everything is sent and nothing is typed EXPECT the page loaded again without a word`() {
        // Prepare
        val expected = listOf(RELOAD)

        // Do
        val actual = seen()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page is hidden EXPECT it left alone`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        val actual = seen(visible = CompletableDeferred())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN something was typed EXPECT a message instead of a reload`() {
        // Prepare
        val expected = listOf(
            listOf("Экран погас. Все записанные правки отправлены. Незаконченную форму нужно будет заполнить заново. Обновите страницу."),
            listOf("Экран погас. Все записанные правки отправлены. Проверьте, записалось ли последнее, что вы набирали. Обновите страницу."),
        )

        // Do
        val actual = listOf(seen(form = true), seen(field = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the context is lost again within a minute EXPECT a message, after a minute a reload`() {
        // Prepare
        val expected = listOf(listOf("Экран снова погас. Все записанные правки отправлены. Обновите страницу."), listOf(RELOAD))

        // Do
        val actual = listOf(seen(lastReload = 60_000), seen(lastReload = 40_000))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits cannot be sent EXPECT their number told and a reload once they are`() {
        // Prepare
        val expected = listOf(
            "Экран погас. Не удалось отправить 2 правки: после обновления страницы они пропадут. Не закрывайте вкладку, мы пробуем отправить ещё.",
            RELOAD,
        )

        // Do
        val actual = seen(left = { if (it < 3) 2 else 0 })

        // Check
        assertEquals(expected, actual)
    }
}
