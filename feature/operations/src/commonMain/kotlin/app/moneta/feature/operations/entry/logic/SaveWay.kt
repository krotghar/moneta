package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.isOneTime
import kotlinx.datetime.LocalDate

/** What «Сохранить» of the entry screen writes (7.6: an operation dated after today waits as a one-time rule). */
internal enum class SaveWay {
    /** A new operation. */
    Create,

    /** A new one-time rule instead of an operation dated after today. */
    Plan,

    /** The edited operation stays an operation. */
    Update,

    /** The edited operation moved past today: it becomes a one-time rule. An operation posted from a rule stays an operation. */
    Replan,

    /** The occurrence is posted as an operation. */
    Post,

    /** A one-time rule moved to another date after today: the rule is updated, nothing is posted. */
    Reschedule,

    /** «Провести» of a repeating rule dated after today: refused, it would be an operation counted by itself. */
    FuturePostRefused,
    ;

    /** Saving waits as a one-time rule: the draft gets the future note and no tags. */
    val waits: Boolean get() = this == Plan || this == Replan || this == Reschedule

    companion object {
        /**
         * [posting] is the rule of «Провести»; [editing] says an existing operation is edited, [editingPosted] that it was
         * posted from a rule: turning it into a one-time rule would make that occurrence wait again.
         */
        fun of(date: LocalDate, today: LocalDate, editing: Boolean, posting: RecurringOperation?, editingPosted: Boolean = false): SaveWay {
            val future = date > today
            return when {
                posting != null && !future -> Post
                posting != null -> if (posting.isOneTime) Reschedule else FuturePostRefused
                editing -> if (future && !editingPosted) Replan else Update
                else -> if (future) Plan else Create
            }
        }

        const val FUTURE_POST_MESSAGE = "Провести можно датой не позже сегодняшней"

        /** Under the date of a draft dated after today. */
        const val FUTURE_NOTE_DEBT = "Будущая дата: долг будет ждать «Провести» и до него не попадёт в балансы и бюджет"

        const val FUTURE_NOTE = "Будущая дата: операция будет ждать «Провести» и до него не попадёт в балансы и бюджет. Метки — при проведении"
    }
}

/**
 * The date «Провести» starts with. A repeating rule is posted today. A one-time rule keeps the day it was entered for,
 * but not later than today, so that «Провести сейчас» posts; «Изменить» ([editPlanned]) keeps its planned date as is.
 */
internal fun postDate(rule: RecurringOperation, occurrenceDate: LocalDate, today: LocalDate, editPlanned: Boolean = false): LocalDate = when {
    editPlanned -> occurrenceDate
    rule.isOneTime -> minOf(occurrenceDate, today)
    else -> today
}
