package app.moneta.feature.widgets.ios

import kotlin.math.roundToLong

private const val LARGEST = 1e12

/** A sum from Siri or Shortcuts in minor units, [units] of them after the comma; `null` for nothing, a minus and what is too big for a price. */
fun minorOf(amount: Double, units: Int): Long? {
    var scale = 1L
    repeat(units) { scale *= 10 }
    if (!amount.isFinite() || amount <= 0 || amount > LARGEST) return null
    return (amount * scale).roundToLong().takeIf { it > 0 }
}
