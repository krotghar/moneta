package app.moneta.sync.protocol.entity

import kotlinx.serialization.Serializable

/*
 * Типизированные наборы полей по сущностям. Все свойства nullable с `null` по умолчанию: запись на проводе
 * содержит только присланные поля. Форматы значений: даты "yyyy-MM-dd", месяцы "yyyy-MM", моменты и деньги — Long
 * (epoch millis / минорные единицы), курсы и ставки — масштабированный Long (10 знаков), enum — имя строкой.
 * `deletedAt` — момент удаления (epoch millis) или `null` для живой записи.
 */

@Serializable
data class AccountFields(
    val name: String? = null,
    val type: String? = null,
    val currency: String? = null,
    val inBudget: Boolean? = null,
    val archived: Boolean? = null,
    val startBalance: Long? = null,
    val startDate: String? = null,
    val termsInterestRate: Long? = null,
    val termsStartDate: String? = null,
    val termsPeriodCount: Int? = null,
    val termsPeriodUnit: String? = null,
    val termsCapitalization: Boolean? = null,
    val termsPayoffStep: Int? = null,
    val termsPayoffUnit: String? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val rateBank: String? = null,
    val paymentSystem: String? = null,
    val countInSavings: Boolean? = null,
    val goalAmount: Long? = null,
    val goalDate: String? = null,
    val loanAmount: Long? = null,
    val loanPaymentKind: String? = null,
    val loanPayment: Long? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class CategoryFields(
    val parentId: String? = null,
    val name: String? = null,
    val kind: String? = null,
    val archived: Boolean? = null,
    val isSystem: Boolean? = null,
    val color: Long? = null,
    val icon: String? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class PayeeFields(
    val name: String? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class TagFields(
    val name: String? = null,
    val archived: Boolean? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class OperationFields(
    val kind: String? = null,
    val date: String? = null,
    val outcomeAccountId: String? = null,
    val outcomeAmount: Long? = null,
    val incomeAccountId: String? = null,
    val incomeAmount: Long? = null,
    val categoryId: String? = null,
    val payeeId: String? = null,
    val comment: String? = null,
    val recurringOperationId: String? = null,
    val originalPayee: String? = null,
    val originalAmount: Long? = null,
    val originalCurrency: String? = null,
    val conversionSource: String? = null,
    val tagIds: List<String>? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val reconciled: Boolean? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class RecurringOperationFields(
    val kind: String? = null,
    val outcomeAccountId: String? = null,
    val outcomeAmount: Long? = null,
    val incomeAccountId: String? = null,
    val incomeAmount: Long? = null,
    val categoryId: String? = null,
    val payeeId: String? = null,
    val comment: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val intervalUnit: String? = null,
    val intervalStep: Int? = null,
    val weekdays: List<Int>? = null,
    val monthDay: Int? = null,
    val occurrenceCount: Int? = null,
    val trackFrom: String? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class RecurringOccurrenceFields(
    val recurringOperationId: String? = null,
    val date: String? = null,
    val state: String? = null,
    val operationId: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class BudgetAllocationFields(
    val categoryId: String? = null,
    val month: String? = null,
    val amount: Long? = null,
    val currency: String? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class CategoryGoalFields(
    val categoryId: String? = null,
    val type: String? = null,
    val amount: Long? = null,
    val currency: String? = null,
    val targetMonth: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class ExchangeRateFields(
    val date: String? = null,
    val baseCurrency: String? = null,
    val quoteCurrency: String? = null,
    val rate: Long? = null,
    val source: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class SettingFields(
    val value: String? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class HiddenRecurringPatternFields(
    val deletedAt: Long? = null,
)

@Serializable
data class SavingsGoalFields(
    val accountId: String? = null,
    val name: String? = null,
    val targetAmount: Long? = null,
    val targetDate: String? = null,
    val sortOrder: Long? = null,
    val closedAt: Long? = null,
    val deletedAt: Long? = null,
)

@Serializable
data class GoalMoveFields(
    val goalId: String? = null,
    val date: String? = null,
    val amount: Long? = null,
    val operationId: String? = null,
    val deletedAt: Long? = null,
)
