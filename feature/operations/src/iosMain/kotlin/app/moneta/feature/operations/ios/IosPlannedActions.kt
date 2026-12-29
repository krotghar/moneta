package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosPlanned
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.table.OperationEdits
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import kotlin.uuid.Uuid

/** The buttons of the sheet of a planned payment; each leaves a step to take back. */
class IosPlannedActions(koin: Koin) {
    private val edits: OperationEdits = koin.get()

    fun post(planned: IosPlanned, onForm: (IosEntryTarget) -> Unit) {
        val key = planned.key
        edits.post(key, onForm = { onForm(key.toTarget()) }, onPosted = { Haptics.success() })
    }

    fun skip(planned: IosPlanned) {
        edits.skip(planned.key)
    }

    private val IosPlanned.key get() = OccurrenceKey(RecurringOperationId(Uuid.parse(ruleId)), LocalDate.parse(date))
}
