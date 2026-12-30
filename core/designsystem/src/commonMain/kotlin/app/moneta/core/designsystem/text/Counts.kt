package app.moneta.core.designsystem.text

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.ruCount
import app.moneta.core.model.money.Money

/** «Архив · 3». */
fun countLabel(name: String, count: Int): String = "$name · $count"

/** «2 операции без категории». */
fun uncategorizedCount(count: Int): String = ruCount(count, "операция", "операции", "операций") + " без категории"

/** «2 операции без категории · 3 500 ֏»: the line that leads to the spending to categorize (budget and feed, 8.6). */
fun uncategorizedTitle(count: Int, total: Money): String = "${uncategorizedCount(count)} · ${formatAmount(total, AmountSign.None)}"

/** «Перерасход · 2 конверта». */
fun overspentCount(count: Int): String = "${Words.OVERSPENT} · ${ruCount(count, "конверт", "конверта", "конвертов")}"

/** «Перерасход · 2 конверта · 3 120 ֏». */
fun overspentTitle(count: Int, total: Money): String = "${overspentCount(count)} · ${formatAmount(total, AmountSign.None)}"
