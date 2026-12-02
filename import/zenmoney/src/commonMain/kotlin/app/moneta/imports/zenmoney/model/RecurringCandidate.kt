package app.moneta.imports.zenmoney.model

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

data class RecurringCandidate(
    val zenId: String,
    val kind: OperationKind,
    val amount: Money,
    val accountName: String,
    val categoryName: String?,
    val payeeName: String?,
    val unit: PeriodUnit,
    val step: Int,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val startDate: LocalDate,
    val alreadyImported: Boolean,
)
