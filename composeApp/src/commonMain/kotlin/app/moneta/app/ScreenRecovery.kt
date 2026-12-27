package app.moneta.app

import app.moneta.core.designsystem.format.ruPlural
import kotlinx.coroutines.delay

private const val SETTLE_MILLIS = 500L
private const val RECHECK_MILLIS = 2_000L
private const val AGAIN_MILLIS = 60_000L

/** The page around the app, which can still speak and load itself again when the app cannot draw. */
interface LostScreenPage {
    /** Returns once the page is on screen. */
    suspend fun awaitVisible()

    /** [offerReload] — with the button that loads the page again. */
    fun say(text: String, offerReload: Boolean)

    fun reload()
}

/**
 * The browser has taken the drawing context away and the app is blank for good: writes and sends what there is, then
 * loads the page again, or says what would be lost and leaves it to the user. [lastReload] — when it did so last.
 */
class ScreenRecovery(
    private val work: OpenWork,
    private val page: LostScreenPage,
    private val send: suspend () -> Unit,
    private val unsent: () -> Long,
    private val now: () -> Long,
    private val lastReload: Long?,
) {
    suspend fun run() {
        // A hidden page draws no frames, so the shell would not close; and nobody waits for it.
        page.awaitVisible()
        val form = work.isFormTyped()
        val field = work.isFieldTyped()
        val again = lastReload != null && now() - lastReload < AGAIN_MILLIS
        page.say(SAVING, offerReload = false)
        work.close()
        delay(SETTLE_MILLIS)
        send()
        while (true) {
            val left = unsent()
            if (left == 0L && !form && !field && !again) {
                page.awaitVisible()
                page.reload()
                return
            }
            page.say(textOf(left, form, field, again), offerReload = true)
            if (left == 0L) return
            delay(RECHECK_MILLIS)
        }
    }

    private fun textOf(left: Long, form: Boolean, field: Boolean, again: Boolean): String = listOfNotNull(
        if (again) "Экран снова погас." else "Экран погас.",
        when {
            left == 0L -> "Все записанные правки отправлены."
            else -> "Не удалось отправить $left ${ruPlural(left.toInt(), "правку", "правки", "правок")}: после обновления страницы " +
                "${if (left == 1L) "она пропадёт" else "они пропадут"}. Не закрывайте вкладку, мы пробуем отправить ещё."
        },
        "Незаконченную форму нужно будет заполнить заново.".takeIf { form },
        "Проверьте, записалось ли последнее, что вы набирали.".takeIf { field },
        "Обновите страницу.".takeIf { left == 0L },
    ).joinToString(" ")

    private companion object {
        const val SAVING = "Экран погас. Сохраняем правки…"
    }
}
