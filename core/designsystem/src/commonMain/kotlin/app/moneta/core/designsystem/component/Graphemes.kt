package app.moneta.core.designsystem.component

private const val JOINER = 0x200D

/** The end of the character a reader sees at [start]: an emoji of several code points and a letter with its marks are one. */
internal fun String.graphemeEnd(start: Int): Int {
    if (start >= length) return length
    val first = codeAt(start)
    var end = start + sizeOf(first)
    // Two letters of a flag.
    if (isFlagLetter(first) && end < length && isFlagLetter(codeAt(end))) end += 2
    while (end < length) {
        val next = codeAt(end)
        end += when {
            next == JOINER -> if (end + 1 < length) 1 + sizeOf(codeAt(end + 1)) else 1
            isExtension(next) -> sizeOf(next)
            else -> return end
        }
    }
    return end
}

/** The start of the character a reader sees before [end]. */
internal fun String.graphemeStart(end: Int): Int {
    var start = 0
    while (true) {
        val next = graphemeEnd(start)
        if (next >= end) return start
        start = next
    }
}

private fun String.codeAt(index: Int): Int {
    val high = this[index]
    if (!high.isHighSurrogate() || index + 1 >= length || !this[index + 1].isLowSurrogate()) return high.code
    return 0x10000 + ((high.code - 0xD800) shl 10) + (this[index + 1].code - 0xDC00)
}

private fun sizeOf(code: Int): Int = if (code >= 0x10000) 2 else 1

private fun isFlagLetter(code: Int): Boolean = code in 0x1F1E6..0x1F1FF

/** A variation, a skin tone, a tag of a flag, a mark over a letter. */
private fun isExtension(code: Int): Boolean = when {
    code in 0xFE00..0xFE0F || code in 0x1F3FB..0x1F3FF || code in 0xE0020..0xE007F -> true
    code >= 0x10000 -> false
    else -> when (code.toChar().category) {
        CharCategory.NON_SPACING_MARK, CharCategory.ENCLOSING_MARK, CharCategory.COMBINING_SPACING_MARK -> true
        else -> false
    }
}
