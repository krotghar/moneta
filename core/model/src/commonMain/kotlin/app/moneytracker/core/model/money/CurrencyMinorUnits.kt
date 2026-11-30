package app.moneytracker.core.model.money

object CurrencyMinorUnits {
    private val zeroDigits = setOf(
        "BIF", "CLP", "DJF", "GNF", "ISK", "JPY", "KMF", "KRW", "PYG", "RWF", "UGX", "UYI", "VND", "VUV",
        "XAF", "XOF", "XPF",
    )
    private val threeDigits = setOf("BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND")
    private val fourDigits = setOf("CLF", "UYW")

    fun of(code: CurrencyCode): Int = when (code.value) {
        in zeroDigits -> 0
        in threeDigits -> 3
        in fourDigits -> 4
        else -> 2
    }
}
