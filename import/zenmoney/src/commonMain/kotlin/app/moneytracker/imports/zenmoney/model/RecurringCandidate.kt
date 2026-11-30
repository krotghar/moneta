package app.moneytracker.imports.zenmoney.model

import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationKind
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
    val startDate: LocalDate,
    val alreadyImported: Boolean,
)
