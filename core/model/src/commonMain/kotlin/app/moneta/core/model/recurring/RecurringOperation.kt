package app.moneta.core.model.recurring

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class RecurringOperationId(val value: Uuid)

data class RecurrenceRule(
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val unit: PeriodUnit,
    val step: Int,
) {
    init {
        if (step <= 0) throw DomainException.InvalidInput("Recurrence step must be positive: $step")
    }
}

data class RecurringOperationInput(
    val details: OperationDetails,
    val comment: String?,
    val rule: RecurrenceRule,
)

data class RecurringOperation(
    val id: RecurringOperationId,
    val details: OperationDetails,
    val comment: String?,
    val rule: RecurrenceRule,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
)
