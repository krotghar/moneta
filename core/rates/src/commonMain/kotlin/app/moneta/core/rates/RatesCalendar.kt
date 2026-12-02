package app.moneta.core.rates

import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.money.CurrencyCode
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** All stored rates are `currency -> AMD`: how many drams one unit of the currency costs. */
object RatesCalendar {
    val AMD: CurrencyCode = CurrencyCode("AMD")

    /** Rate dates are Yerevan calendar dates, as published by the Central Bank of Armenia. */
    val yerevan: TimeZone = AppCalendar.timeZone

    /** The earliest date the CBA archive answers for. */
    val OFFICIAL_HISTORY_START: LocalDate = LocalDate(2000, 1, 11)

    fun today(clock: Clock): LocalDate = clock.todayIn(yerevan)
}
