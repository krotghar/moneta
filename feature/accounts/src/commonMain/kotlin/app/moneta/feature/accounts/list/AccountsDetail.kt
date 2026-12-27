package app.moneta.feature.accounts.list

import androidx.compose.runtime.saveable.Saver
import app.moneta.core.model.account.AccountType

/** What the right column of «Счета» shows on a wide window; nothing selected is `null`. */
internal sealed interface AccountsDetail {
    data class Card(val accountId: String) : AccountsDetail

    data class Edit(val accountId: String) : AccountsDetail

    /** [type] `null` — the form's own default. */
    data class New(val type: AccountType? = null) : AccountsDetail

    data class Goal(val accountId: String, val goalId: String) : AccountsDetail

    /** [goalId] `null` — a new goal. */
    data class GoalForm(val accountId: String, val goalId: String? = null) : AccountsDetail

    /** [source] `null` — «Разложить», a goal — «Переложить» out of it. */
    data class Split(val accountId: String, val source: String? = null) : AccountsDetail

    data class TakeBack(val accountId: String) : AccountsDetail

    data class Person(val payeeId: String) : AccountsDetail

    data class Debt(val payeeId: String? = null, val kind: String? = null) : AccountsDetail
}

/** The account the detail is about; `null` for those that are not about one. */
internal val AccountsDetail.accountId: String?
    get() = when (this) {
        is AccountsDetail.Card -> this.accountId
        is AccountsDetail.Edit -> this.accountId
        is AccountsDetail.Goal -> this.accountId
        is AccountsDetail.GoalForm -> this.accountId
        is AccountsDetail.Split -> this.accountId
        is AccountsDetail.TakeBack -> this.accountId
        is AccountsDetail.New, is AccountsDetail.Person, is AccountsDetail.Debt -> null
    }

private const val SEPARATOR = ":"
private const val NEW_KEY = "new"
private const val CARD_KEY = "card"
private const val EDIT_KEY = "edit"
private const val GOAL_KEY = "goal"
private const val GOAL_FORM_KEY = "goalForm"
private const val SPLIT_KEY = "split"
private const val TAKE_BACK_KEY = "takeBack"
private const val PERSON_KEY = "person"
private const val DEBT_KEY = "debt"

/** A key and the fields of the variant, `:` between them; an absent field is empty. Ids and names have no `:`. */
internal val AccountsDetailSaver: Saver<AccountsDetail?, String> = Saver(
    save = { detail ->
        val parts = when (detail) {
            null -> listOf("")
            is AccountsDetail.Card -> listOf(CARD_KEY, detail.accountId)
            is AccountsDetail.Edit -> listOf(EDIT_KEY, detail.accountId)
            is AccountsDetail.New -> listOfNotNull(NEW_KEY, detail.type?.name)
            is AccountsDetail.Goal -> listOf(GOAL_KEY, detail.accountId, detail.goalId)
            is AccountsDetail.GoalForm -> listOf(GOAL_FORM_KEY, detail.accountId, detail.goalId.orEmpty())
            is AccountsDetail.Split -> listOf(SPLIT_KEY, detail.accountId, detail.source.orEmpty())
            is AccountsDetail.TakeBack -> listOf(TAKE_BACK_KEY, detail.accountId)
            is AccountsDetail.Person -> listOf(PERSON_KEY, detail.payeeId)
            is AccountsDetail.Debt -> listOf(DEBT_KEY, detail.payeeId.orEmpty(), detail.kind.orEmpty())
        }
        parts.joinToString(SEPARATOR)
    },
    restore = { saved -> restoreDetail(saved.split(SEPARATOR)) },
)

private fun restoreDetail(parts: List<String>): AccountsDetail? {
    fun field(index: Int): String? = parts.getOrNull(index)?.takeIf { it.isNotEmpty() }
    val first = field(1)
    val second = field(2)
    return when (parts.first()) {
        NEW_KEY -> AccountsDetail.New(AccountType.entries.firstOrNull { it.name == first })
        CARD_KEY -> first?.let { AccountsDetail.Card(it) }
        EDIT_KEY -> first?.let { AccountsDetail.Edit(it) }
        GOAL_KEY -> if (first != null && second != null) AccountsDetail.Goal(first, second) else null
        GOAL_FORM_KEY -> first?.let { AccountsDetail.GoalForm(it, second) }
        SPLIT_KEY -> first?.let { AccountsDetail.Split(it, second) }
        TAKE_BACK_KEY -> first?.let { AccountsDetail.TakeBack(it) }
        PERSON_KEY -> first?.let { AccountsDetail.Person(it) }
        DEBT_KEY -> AccountsDetail.Debt(first, second)
        else -> null
    }
}

/** The account of the detail is gone from the list (deleted elsewhere): close the column. */
internal fun onAccountsChanged(detail: AccountsDetail?, ids: Set<String>): AccountsDetail? {
    val accountId = detail?.accountId
    return if (accountId != null && accountId !in ids) null else detail
}
