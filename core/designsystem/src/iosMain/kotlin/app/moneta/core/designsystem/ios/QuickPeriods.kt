package app.moneta.core.designsystem.ios

import app.moneta.core.designsystem.component.PeriodPick
import app.moneta.core.designsystem.component.QuickRange
import app.moneta.core.designsystem.component.quickRange
import kotlinx.datetime.LocalDate

/** The ready ranges of the «Период» sheet with their names. */
fun quickPeriods(today: LocalDate): List<Pair<String, PeriodPick.Range>> = QuickRange.entries.map { it.label to quickRange(it, today) }
