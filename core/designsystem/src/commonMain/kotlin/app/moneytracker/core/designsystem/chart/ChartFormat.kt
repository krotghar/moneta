package app.moneytracker.core.designsystem.chart

import kotlin.math.abs

private const val THOUSAND = 1_000L
private const val MILLION = 1_000_000L

/**
 * Axis and calendar label of a whole-unit amount: «0», «900», «5к», «1,5к», «250к», «1,2 млн», negative with U+2212.
 * Thousands keep one decimal below 10к; millions keep one decimal (a zero one is dropped). «млн» follows a
 * no-break space. Rounding is half away from zero.
 */
fun compactAmountLabel(value: Long): String {
    val sign = if (value < 0) "−" else ""
    val absolute = abs(value)
    val tenthsOfThousand = roundDiv(absolute, THOUSAND / 10)
    val text = when {
        absolute < THOUSAND -> absolute.toString()
        tenthsOfThousand < 100 -> decimal(tenthsOfThousand) + "к"
        roundDiv(absolute, THOUSAND) < THOUSAND -> roundDiv(absolute, THOUSAND).toString() + "к"
        else -> decimal(roundDiv(absolute, MILLION / 10)) + " млн"
    }
    return sign + text
}

private fun roundDiv(value: Long, divisor: Long): Long = (value + divisor / 2) / divisor

private fun decimal(tenths: Long): String =
    if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10},${tenths % 10}"
