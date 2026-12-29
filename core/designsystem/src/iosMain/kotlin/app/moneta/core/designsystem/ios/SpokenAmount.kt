package app.moneta.core.designsystem.ios

private val currencyWords = mapOf('֏' to "драмов", '$' to "долларов", '€' to "евро", '₽' to "рублей", '₾' to "лари", '¥' to "иен", '₸' to "тенге")

/** «−6 400 ֏» for VoiceOver: the minus and the currency as words, the thousands without gaps. */
fun spokenAmount(text: String): String = buildString {
    text.forEach { char ->
        when {
            char == '\u2212' -> append("минус ")
            char == '\u2006' || char == '\u2060' || char == '\u202F' -> Unit
            char in currencyWords -> append(currencyWords.getValue(char))
            else -> append(char)
        }
    }
}
