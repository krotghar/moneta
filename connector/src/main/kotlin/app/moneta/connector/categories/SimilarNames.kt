package app.moneta.connector.categories

import app.moneta.connector.tool.normalize

private val SEPARATORS = Regex("""[^\p{L}\p{M}\p{N}]+""")

/**
 * Похожи ли имена категорий: те же слова, слова одного входят в другое или опечатка в букву-две. Регистр, `ё`, знаки
 * и эмодзи не важны.
 */
internal fun similarNames(first: String, second: String): Boolean {
    val a = words(first)
    val b = words(second)
    // Имя из одних значков сравнивать по словам нечем.
    if (a.isEmpty() || b.isEmpty()) return normalize(first) == normalize(second)
    if (a.toSet().containsAll(b) || b.toSet().containsAll(a)) return true
    val left = a.joinToString(" ")
    val right = b.joinToString(" ")
    val length = minOf(left.length, right.length)
    val allowed = when {
        length >= 9 -> 2
        length >= 5 -> 1
        else -> return false
    }
    return distance(left, right) <= allowed
}

private fun words(name: String): List<String> =
    normalize(name).split(SEPARATORS).filter { word -> word.any { it.isLetterOrDigit() } }

/** Расстояние Левенштейна. */
private fun distance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for (j in 1..b.length) {
            val replace = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(replace, previous[j] + 1, current[j - 1] + 1)
        }
        previous = current
    }
    return previous[b.length]
}
