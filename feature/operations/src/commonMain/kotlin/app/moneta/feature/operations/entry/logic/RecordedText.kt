package app.moneta.feature.operations.entry.logic

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.common.AppCalendar
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/** «Добавил(а): Аня · 26 декабря, 14:15»; without sync there is no [author] — «Записано 26 декабря, 14:15». */
internal fun recordedText(createdAt: Instant, author: String?, today: LocalDate): String {
    val moment = RuDates.dayTime(createdAt.toLocalDateTime(AppCalendar.timeZone), today)
    return if (author == null) "Записано $moment" else "Добавил(а): $author · $moment"
}
