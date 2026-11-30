package app.moneytracker.feature.currency.ui

import app.moneytracker.core.designsystem.format.groupThousands
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.feature.currency.history.HistoryNotice
import app.moneytracker.feature.currency.history.ManualRateError
import app.moneytracker.feature.currency.rates.RefreshStatus
import kotlinx.datetime.LocalDate

private const val NBSP = ' '
private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

/**
 * Rate for display: `400.5` → `400,50`, `1284.125` → `1 284,13`, `2.56781` → `2,5678`, `0.00018451` → `0,0001845`.
 * Market rates arrive with up to 10 decimals, so the value is rounded half up: two decimals from 100, four
 * from 1, four significant digits below 1. Thousands by a no-break space, at least two decimals.
 */
internal fun formatRate(rate: FixedDecimal): String {
    val (intPart, fracPart) = roundedParts(rate)
    return groupThousands(intPart) + "," + fracPart.padEnd(2, '0')
}

/** The same rounded number for an input field: no grouping, comma decimal, trailing zeros dropped. */
internal fun formatRateInput(rate: FixedDecimal): String {
    val (intPart, fracPart) = roundedParts(rate)
    return if (fracPart.isEmpty()) intPart else "$intPart,$fracPart"
}

private fun roundedParts(rate: FixedDecimal): Pair<String, String> {
    val scaled = rate.scaled
    val unit = POW10[FixedDecimal.SCALE]
    val decimals = when {
        scaled >= 100 * unit -> 2
        scaled >= unit -> 4
        else -> (FixedDecimal.SCALE - scaled.toString().length + 4).coerceIn(4, FixedDecimal.SCALE)
    }
    val step = POW10[FixedDecimal.SCALE - decimals]
    val rounded = (scaled + step / 2) / step
    val intPart = (rounded / POW10[decimals]).toString()
    val fracPart = (rounded % POW10[decimals]).toString().padStart(decimals, '0').trimEnd('0')
    return intPart to fracPart
}

private val POW10 = LongArray(FixedDecimal.SCALE + 1).also { powers ->
    powers[0] = 1
    for (i in 1 until powers.size) powers[i] = powers[i - 1] * 10
}

/** `27 ноября` in the current year, `27 ноября 2025` otherwise. */
internal fun formatDate(date: LocalDate, today: LocalDate): String {
    val dayMonth = "${date.day}$NBSP${monthsGenitive[date.month.ordinal]}"
    return if (date.year == today.year) dayMonth else "$dayMonth$NBSP${date.year}"
}

/** [short] for list rows next to the date, where the market note does not fit. */
internal fun sourceLabel(source: RateSource, short: Boolean = false): String = when (source) {
    RateSource.CBA -> "ЦБ Армении"
    RateSource.MARKET -> if (short) "рыночный" else "рыночный, заменится официальным"
    RateSource.MANUAL -> "изменён вручную"
}

/** Status line under «ЦБ Армении · раз в день»; [isError] paints it red. */
internal data class StatusText(val text: String, val isError: Boolean)

internal fun refreshStatusText(status: RefreshStatus, today: LocalDate): StatusText = when (status) {
    RefreshStatus.Idle -> StatusText("Курсы загружаются при запуске приложения", isError = false)
    RefreshStatus.InProgress -> StatusText("Загружаем курсы…", isError = false)
    is RefreshStatus.Finished -> when (val result = status.result) {
        RefreshResult.NothingToTrack -> StatusText("Счетов в другой валюте нет — курсы не нужны", isError = false)
        RefreshResult.UpToDate -> StatusText("Курсы на сегодня уже загружены", isError = false)
        is RefreshResult.Failed -> StatusText("Не удалось загрузить курсы. Проверьте интернет и повторите", isError = true)
        is RefreshResult.Updated -> updatedText(result, today)
    }
}

private fun updatedText(result: RefreshResult.Updated, today: LocalDate): StatusText {
    val parts = buildList {
        result.officialDate?.takeIf { result.official.isNotEmpty() }
            ?.let { add("Официальный курс на ${formatDate(it, today)}") }
        if (result.officialError != null) add("ЦБ Армении не ответил")
        if (result.market.isNotEmpty()) add("рыночный: ${result.market.joinToString { it.value }}")
        if (result.missing.isNotEmpty()) add("нет курса: ${result.missing.joinToString { it.value }}")
    }
    return StatusText(parts.joinToString(" · "), isError = result.missing.isNotEmpty())
}

internal fun manualRateErrorText(error: ManualRateError): String = when (error) {
    ManualRateError.NOT_A_NUMBER -> "Введите число, например 400,12"
    ManualRateError.NOT_POSITIVE -> "Курс должен быть больше нуля"
    ManualRateError.FUTURE_DATE -> "Курс на будущую дату задать нельзя"
}

internal fun historyNoticeText(notice: HistoryNotice): String = when (notice) {
    HistoryNotice.SAVE_FAILED -> "Не удалось сохранить курс. Попробуйте ещё раз"
    HistoryNotice.CLEAR_FAILED -> "Не удалось вернуть официальный курс. Попробуйте ещё раз"
    HistoryNotice.OFFICIAL_NOT_LOADED ->
        "Ручной курс убран, но официальный не загрузился. Он подтянется при следующем обновлении"
}
