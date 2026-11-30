package app.moneytracker.core.model.money

import kotlin.jvm.JvmInline

@JvmInline
value class CurrencyCode(val value: String) {
    init {
        require(value.length == 3 && value.all { it in 'A'..'Z' }) {
            "Currency code must be three uppercase Latin letters: '$value'"
        }
    }

    override fun toString(): String = value
}
