package app.moneytracker.core.designsystem.chart

import kotlin.math.abs
import kotlin.math.sign

/** Steffen's monotone cubic tangents: the curve never overshoots the data between points. */
internal fun monotoneCubicTangents(xs: FloatArray, ys: FloatArray): FloatArray {
    require(xs.size == ys.size)
    val n = xs.size
    if (n < 2) return FloatArray(n)

    val m = FloatArray(n - 1)
    val h = FloatArray(n - 1)
    for (i in 0 until n - 1) {
        h[i] = xs[i + 1] - xs[i]
        m[i] = (ys[i + 1] - ys[i]) / h[i]
    }

    val d = FloatArray(n)
    for (i in 1 until n - 1) {
        if (m[i - 1] * m[i] <= 0f) {
            d[i] = 0f
        } else {
            val p = (m[i - 1] * h[i] + m[i] * h[i - 1]) / (h[i - 1] + h[i])
            d[i] = sign(m[i]) * minOf(2 * abs(m[i - 1]), 2 * abs(m[i]), abs(p))
        }
    }

    if (n > 2) {
        val p0 = m[0] * (1f + h[0] / (h[0] + h[1])) - m[1] * h[0] / (h[0] + h[1])
        d[0] = if (p0 * m[0] <= 0f) 0f else sign(m[0]) * minOf(abs(p0), 2 * abs(m[0]))
        val pn = m[n - 2] * (1f + h[n - 2] / (h[n - 2] + h[n - 3])) - m[n - 3] * h[n - 2] / (h[n - 2] + h[n - 3])
        d[n - 1] = if (pn * m[n - 2] <= 0f) 0f else sign(m[n - 2]) * minOf(abs(pn), 2 * abs(m[n - 2]))
    } else {
        d[0] = m[0]
        d[1] = m[0]
    }

    return d
}

internal fun nearestPointIndex(
    touchX: Float,
    startOffsetPx: Float,
    spacingPx: Float,
    pointCount: Int,
): Int = ((touchX - startOffsetPx) / spacingPx + 0.5f).toInt().coerceIn(0, pointCount - 1)

private const val MAX_INTERVALS = 5
private const val MIN_INTERVALS = 2

/**
 * 3–6 round Y ticks from [min] up to at least [max]: the step is the smallest of 1, 2, 2.5, 5 × 10ⁿ that needs at
 * most five intervals. A non-negative [min] is the first tick as is; a negative one is floored to the step, so 0
 * stays a tick.
 */
internal fun niceTicks(min: Long, max: Long): List<Long> {
    val top = maxOf(max, min + 1)
    fun startOf(step: Long) = if (min < 0) -((-min + step - 1) / step) * step else min
    fun intervalsOf(step: Long) = (top - startOf(step) + step - 1) / step
    val step = niceSteps().first { intervalsOf(it) <= MAX_INTERVALS }
    val intervals = intervalsOf(step).coerceAtLeast(MIN_INTERVALS.toLong())
    return (0..intervals).map { startOf(step) + it * step }
}

private fun niceSteps(): Sequence<Long> = generateSequence(1L) { it * 10 }.flatMap { power ->
    if (power == 1L) sequenceOf(1L, 2L, 5L) else sequenceOf(power, power * 2, power * 5 / 2, power * 5)
}
