package app.moneta.core.designsystem.format

/**
 * An amount or an expression typed or pasted as text, without its spaces; `null` when a space between digits is not a
 * thousands separator. Two copied cells («11000» and «12000» with a tab, a line break or a space between) are not one number.
 */
fun ungroupAmount(text: String): String? {
    val typed = text.trim(::isAmountSpace)
    if (typed.any { it == '\t' || it == '\n' || it == '\r' }) return null
    val groups = typed.split(DigitsApart)
    val joined = groups.indices.drop(1).all { index ->
        val before = groups[index - 1].takeLastWhile(::isDigit)
        val first = index == 1 || before.length < groups[index - 1].length
        val inFraction = groups[index - 1].dropLast(before.length).lastOrNull().let { it == ',' || it == '.' }
        !inFraction && groups[index].takeWhile(::isDigit).length == 3 && (if (first) before.length in 1..3 else before.length == 3)
    }
    return if (joined && groups.none(WideGap::containsMatchIn)) groups.joinToString("").filterNot(::isAmountSpace) else null
}

private const val SPACES = "\u00A0\u2006\u2009\u202F\u2060"

/** One space between two digits, with the invisible joiner our own amounts are written with. */
private val DigitsApart = Regex("(?<=[0-9])\u2060?[ \u00A0\u2006\u2009\u202F]\u2060?(?=[0-9])")

/** More than one space between digits. */
private val WideGap = Regex("(?<=[0-9])[\\s\u00A0\u2006\u2009\u202F\u2060]{2,}(?=[0-9])")

private fun isAmountSpace(char: Char): Boolean = char.isWhitespace() || char in SPACES

private fun isDigit(char: Char): Boolean = char in '0'..'9'
