package app.moneytracker.imports.zenmoney.dto

import kotlinx.serialization.Serializable

@Serializable
data class ZenmoneyDiff(
    val serverTimestamp: Long = 0,
    val instrument: List<ZenInstrument> = emptyList(),
    val user: List<ZenUser> = emptyList(),
    val account: List<ZenAccount> = emptyList(),
    val tag: List<ZenTag> = emptyList(),
    val budget: List<ZenBudget> = emptyList(),
    val merchant: List<ZenMerchant> = emptyList(),
    val reminder: List<ZenReminder> = emptyList(),
    val reminderMarker: List<ZenReminderMarker> = emptyList(),
    val transaction: List<ZenTransaction> = emptyList(),
)

@Serializable
data class ZenInstrument(
    val id: Int,
    val shortTitle: String,
    val rate: ZenAmount? = null,
)

@Serializable
data class ZenUser(
    val id: Long,
    val parent: Long? = null,
    val currency: Int? = null,
    val monthStartDay: Int? = null,
)

@Serializable
data class ZenAccount(
    val id: String,
    val title: String,
    val type: String,
    val instrument: Int? = null,
    val inBalance: Boolean = false,
    val savings: Boolean = false,
    val archive: Boolean = false,
    val startBalance: ZenAmount? = null,
    val balance: ZenAmount? = null,
    val percent: ZenAmount? = null,
    val startDate: String? = null,
    val endDateOffset: Int? = null,
    val endDateOffsetInterval: String? = null,
    val capitalization: Boolean? = null,
    val payoffStep: Int? = null,
    val payoffInterval: String? = null,
    val changed: Long = 0,
)

@Serializable
data class ZenTag(
    val id: String,
    val title: String,
    val parent: String? = null,
    val showIncome: Boolean = false,
    val showOutcome: Boolean = false,
    val archive: Boolean = false,
    val color: Long? = null,
    val icon: String? = null,
    val changed: Long = 0,
)

@Serializable
data class ZenMerchant(
    val id: String,
    val title: String,
    val changed: Long = 0,
)

@Serializable
data class ZenBudget(
    val tag: String? = null,
    val date: String,
    val income: ZenAmount? = null,
    val outcome: ZenAmount? = null,
    val changed: Long = 0,
)

@Serializable
data class ZenReminder(
    val id: String,
    val interval: String? = null,
    val step: Int = 0,
    val points: List<Int> = emptyList(),
    val startDate: String,
    val endDate: String? = null,
    val income: ZenAmount? = null,
    val outcome: ZenAmount? = null,
    val incomeAccount: String? = null,
    val outcomeAccount: String? = null,
    val incomeInstrument: Int? = null,
    val outcomeInstrument: Int? = null,
    val tag: List<String>? = null,
    val merchant: String? = null,
    val payee: String? = null,
    val comment: String? = null,
    val changed: Long = 0,
)

@Serializable
data class ZenReminderMarker(
    val id: String,
    val reminder: String? = null,
    val state: String? = null,
    val date: String? = null,
)

@Serializable
data class ZenTransaction(
    val id: String,
    val date: String,
    val created: Long = 0,
    val changed: Long = 0,
    val deleted: Boolean = false,
    val income: ZenAmount? = null,
    val outcome: ZenAmount? = null,
    val incomeAccount: String? = null,
    val outcomeAccount: String? = null,
    val incomeInstrument: Int? = null,
    val outcomeInstrument: Int? = null,
    /** The amount in the currency of the purchase when it differs from the account currency. */
    val opIncome: ZenAmount? = null,
    val opIncomeInstrument: Int? = null,
    val opOutcome: ZenAmount? = null,
    val opOutcomeInstrument: Int? = null,
    val tag: List<String>? = null,
    val merchant: String? = null,
    val payee: String? = null,
    val originalPayee: String? = null,
    val comment: String? = null,
    val reminderMarker: String? = null,
)
