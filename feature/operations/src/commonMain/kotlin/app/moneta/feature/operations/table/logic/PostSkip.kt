package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.recurring.PlannedOccurrence
import kotlinx.datetime.LocalDate

/** Why «Провести» of several leaves a payment waiting. */
internal enum class PostSkip {
    PastMonth, NeedsForm, NotDue, Posted, Gone,

    /** A failure stopped the posting before it got to them. */
    Failed;

    companion object {
        fun of(occurrence: PlannedOccurrence, way: PostWay, today: LocalDate): PostSkip? = when {
            // Before the way: a payment of a coming month would be said to need the form.
            !occurrence.isDue(today) -> NotDue
            way is PostWay.AskDate -> PastMonth
            way == PostWay.Form -> NeedsForm
            else -> null
        }

        /** «1 за прошлый месяц», «2 нужны формы»: the most frequent first. */
        fun reasons(left: Map<PostSkip, Int>): List<String> = left.entries
            .sortedWith(compareByDescending<Map.Entry<PostSkip, Int>> { it.value }.thenBy { it.key.ordinal })
            .map { (reason, count) ->
                "$count " + when (reason) {
                    PastMonth -> "за прошлый месяц"
                    NeedsForm -> ruPlural(count, "нужна форма", "нужны формы", "нужны формы")
                    NotDue -> ruPlural(count, "ещё не наступила", "ещё не наступили", "ещё не наступило")
                    Posted -> ruPlural(count, "уже проведена", "уже проведены", "уже проведено")
                    Gone -> ruPlural(count, "уже удалена", "уже удалены", "уже удалено")
                    Failed -> ruPlural(count, "не записана", "не записаны", "не записано")
                }
            }
    }
}
