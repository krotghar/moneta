package app.moneta.feature.operations.entry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.navigation.Navigator
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/**
 * «Провести»: the entry screen over a recurring rule. [occurrenceDate] is the planned date, ISO; without it the
 * occurrence of today is meant, where today is the one of [TodaySource].
 */
@Composable
internal fun RecurringPostRoute(navigator: Navigator, recurringId: String, occurrenceDate: String?, editPlanned: Boolean = false) {
    val todaySource = koinInject<TodaySource>()
    val today by produceState<LocalDate?>(null, todaySource) { value = todaySource.observeToday().first() }
    val known = today
    if (occurrenceDate == null && known == null) return
    val target = remember(recurringId, occurrenceDate, known, editPlanned) { postTarget(recurringId, occurrenceDate, known, editPlanned) }
    EntryScreen(navigator, target)
}

/** The target of the entry screen: the planned [occurrenceDate] or, without it, [today]. */
internal fun postTarget(recurringId: String, occurrenceDate: String?, today: LocalDate?, editPlanned: Boolean = false): EntryTarget.Post =
    EntryTarget.Post(
        RecurringOperationId(Uuid.parse(recurringId)),
        occurrenceDate?.let(LocalDate::parse) ?: requireNotNull(today) { "Today is needed without an occurrence date" },
        editPlanned,
    )
