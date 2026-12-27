package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.format.ruPlural

/** What became of an edit or a deletion of [asked] rows: [done] written, [same] had the value already. */
internal data class BulkOutcome(val asked: Int, val done: Int, val same: Int, val skipped: Map<BulkSkip, Int>) {

    /** [title] names the new value; [already] — what is said when every row had it. */
    fun text(title: String, already: String = "у всех уже „$title“"): String = when {
        done == 0 && same == asked -> "Ничего не изменилось: $already"
        done == 0 -> join("Ничего не изменено", alreadySome(), skippedText())
        done == asked -> "$title: ${operations(done)}"
        else -> join("$title: изменено $done из $asked", alreadySome(), skippedText())
    }

    fun deletedText(): String = when (done) {
        0 -> join("Ничего не удалено", skippedText())
        asked -> "Удалено: ${operations(done)}"
        else -> join("Удалено $done из $asked", skippedText())
    }

    private fun alreadySome(): String? = if (same > 0) "у $same уже так" else null

    private fun skippedText(): String? = skipReasons(skipped)?.let { "пропущено: $it" }

    private fun operations(count: Int): String = "$count ${ruPlural(count, "операция", "операции", "операций")}"
}

/** «2 дохода, 1 перевод», the most frequent first; `null` — nothing is left out. */
internal fun skipReasons(skipped: Map<BulkSkip, Int>): String? = skipped.filterValues { it > 0 }.entries
    .sortedWith(compareByDescending<Map.Entry<BulkSkip, Int>> { it.value }.thenBy { it.key.ordinal })
    .takeIf { it.isNotEmpty() }
    ?.joinToString(", ") { (reason, count) -> "$count ${words(reason, count)}" }

private fun words(reason: BulkSkip, count: Int): String = when (reason) {
    BulkSkip.Gone -> ruPlural(count, "уже удалена", "уже удалены", "уже удалено")
    BulkSkip.Planned -> ruPlural(count, "плановая", "плановые", "плановых")
    BulkSkip.Reconciled -> ruPlural(count, "сверена", "сверены", "сверено")
    BulkSkip.Transfer -> ruPlural(count, "перевод", "перевода", "переводов")
    BulkSkip.Debt -> ruPlural(count, "долг", "долга", "долгов")
    BulkSkip.Income -> ruPlural(count, "доход", "дохода", "доходов")
    BulkSkip.Foreign -> "в чужой валюте"
    BulkSkip.OtherCurrency -> "в другой валюте"
    BulkSkip.Future -> "с будущей датой"
    BulkSkip.Goal -> ruPlural(count, "связана с целью", "связаны с целью", "связано с целью")
    BulkSkip.NoField -> "без этого поля"
}

/** Deleting this many at once, or a reconciled operation among several, is asked about first. */
internal const val DELETE_WITHOUT_ASKING = 50

/** The question before deleting [count] operations, [reconciled] of them reconciled; `null` — delete at once. */
internal fun deleteQuestion(count: Int, reconciled: Int): String? {
    if (count <= DELETE_WITHOUT_ASKING && reconciled == 0) return null
    val asked = "Удалить $count ${ruPlural(count, "операцию", "операции", "операций")}?"
    return when {
        reconciled == 0 -> asked
        count == 1 -> "$asked Она сверена."
        else -> "$asked Из них $reconciled ${ruPlural(reconciled, "сверена", "сверены", "сверено")}."
    }
}

internal fun join(vararg parts: String?): String = parts.filterNotNull().joinToString(" · ")
