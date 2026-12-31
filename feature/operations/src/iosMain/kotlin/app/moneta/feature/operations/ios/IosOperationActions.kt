package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosPlanned
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.table.OperationEdits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import kotlin.uuid.Uuid

/** What the rows of any section do with an operation or a planned payment; each leaves a step to take back. The ids and the dates are text. */
class IosOperationActions(private val koin: Koin) {
    private val edits: OperationEdits = koin.get()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** [onForm] — the payment needs the form. */
    fun post(ruleId: String, date: String, onForm: (IosEntryTarget) -> Unit) {
        val key = key(ruleId, date)
        edits.post(key, onForm = { onForm(key.toTarget()) }, onPosted = { Haptics.success() })
    }

    fun skip(ruleId: String, date: String) {
        edits.skip(key(ruleId, date))
    }

    fun delete(operationId: String) {
        edits.delete(operationId(operationId))
    }

    /** What the sheet of a planned payment shows; nothing comes when the rule is gone. */
    fun planned(ruleId: String, date: String, onReady: (IosPlanned) -> Unit) {
        val key = key(ruleId, date)
        scope.launch {
            val rule = koin.get<RecurringOperationRepository>().observeRecurringOperation(key.recurringOperationId).first()?.takeIf { it.meta.deletedAt == null } ?: return@launch
            val lookup = PlannedLookup.of(
                koin.get<AccountRepository>().observeAccounts(includeArchived = true).first(),
                koin.get<CategoryRepository>().observeCategories(includeArchived = true).first(),
                koin.get<PayeeRepository>().observePayees().first(),
            )
            val today = koin.get<TodaySource>().observeToday().first()
            val sheet = PlannedOccurrenceUi.sheet(PlannedOccurrence(rule, key.date), today, lookup) ?: return@launch
            onReady(IosPlanned.of(key, sheet, today))
        }
    }

    private fun key(ruleId: String, date: String) = OccurrenceKey(RecurringOperationId(Uuid.parse(ruleId)), LocalDate.parse(date))
}
