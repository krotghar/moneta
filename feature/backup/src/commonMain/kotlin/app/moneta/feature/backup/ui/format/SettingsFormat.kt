package app.moneta.feature.backup.ui.format

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.ruCount
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.ThemeMode
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** «28 ноября, 21:40»; the year is added only when it differs from [today]'s. */
internal fun formatBackupDate(instant: Instant, timeZone: TimeZone, today: LocalDate): String =
    RuDates.dayTime(instant.toLocalDateTime(timeZone), today)

internal fun categoriesSubtitle(categoryCount: Int, tagCount: Int): String {
    val categories = ruCount(categoryCount, "категория", "категории", "категорий")
    val tags = ruCount(tagCount, "метка", "метки", "меток")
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
