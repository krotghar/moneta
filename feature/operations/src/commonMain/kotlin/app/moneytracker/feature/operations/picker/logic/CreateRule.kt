package app.moneytracker.feature.operations.picker.logic

internal object CreateRule {
    /** «Создать» is offered for a non-blank query that is not an existing name (case-insensitive). */
    fun canCreate(query: String, names: List<String>): Boolean {
        val needle = query.trim()
        return needle.isNotEmpty() && names.none { it.equals(needle, ignoreCase = true) }
    }
}
