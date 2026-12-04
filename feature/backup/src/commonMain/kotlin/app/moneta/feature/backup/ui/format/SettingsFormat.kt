package app.moneta.feature.backup.ui.format

import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.ThemeMode
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

/** «28 ноября, 21:40»; the year is added only when it differs from [today]'s. */
internal fun formatBackupDate(instant: Instant, timeZone: TimeZone, today: LocalDate): String {
    val local = instant.toLocalDateTime(timeZone)
    val month = monthsGenitive[local.month.ordinal]
    val year = if (local.year == today.year) "" else " ${local.year}"
    val hour = local.hour.toString().padStart(2, '0')
    val minute = local.minute.toString().padStart(2, '0')
    return "${local.day} $month$year, $hour:$minute"
}

internal fun pluralRu(count: Int, one: String, few: String, many: String): String {
    val lastTwo = count % 100
    val last = count % 10
    return when {
        lastTwo in 11..14 -> many
        last == 1 -> one
        last in 2..4 -> few
        else -> many
    }
}

internal fun categoriesSubtitle(categoryCount: Int, tagCount: Int): String {
    val categories = "$categoryCount ${pluralRu(categoryCount, "категория", "категории", "категорий")}"
    val tags = "$tagCount ${pluralRu(tagCount, "метка", "метки", "меток")}"
    return "$categories · $tags"
}

/** «֏ AMD», «$ USD»; just the code when the currency has no sign of its own. */
internal fun currencyLabel(currency: CurrencyCode): String {
    val symbol = currencySymbol(currency)
    return if (symbol == currency.value) currency.value else "$symbol ${currency.value}"
}

/** Subtitle of the import row: when the last import finished, or that there was none. */
internal fun importSubtitle(lastImportAt: Instant?, timeZone: TimeZone, today: LocalDate): String =
    if (lastImportAt == null) "ещё не было" else "последний — ${formatBackupDate(lastImportAt, timeZone, today)}"

/** Subtitle of the rates row: when the rates were updated last, or just the schedule if there are no rates yet. */
internal fun ratesSubtitle(updatedAt: Instant?, timeZone: TimeZone, today: LocalDate): String =
    if (updatedAt == null) "ЦБ Армении · раз в день" else "ЦБ Армении · обновлено ${formatBackupDate(updatedAt, timeZone, today)}"

internal fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.System -> "как в системе"
    ThemeMode.Light -> "светлая"
    ThemeMode.Dark -> "тёмная"
}

internal fun colorSourceLabel(source: ColorSource): String = when (source) {
    ColorSource.Wallpaper -> "как обои"
    ColorSource.Moneta -> "moneta"
}
