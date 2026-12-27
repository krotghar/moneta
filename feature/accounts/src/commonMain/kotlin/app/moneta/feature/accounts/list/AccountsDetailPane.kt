package app.moneta.feature.accounts.list

import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.card.AccountCard
import app.moneta.feature.accounts.editor.EditAccountCard
import app.moneta.feature.accounts.editor.NewAccountCard
import app.moneta.feature.accounts.goals.GoalCard
import app.moneta.feature.accounts.goals.GoalFormCard
import app.moneta.feature.accounts.goals.GoalSplitCard
import app.moneta.feature.accounts.goals.GoalTakeBackCard
import app.moneta.feature.accounts.navigation.AccountsSlots

/**
 * The card of «Счета» on a wide window. Closing goes one step back without asking: from a form or a goal of an account
 * to the card of the account, from a debt of a person to the person, otherwise the column is closed.
 */
@Composable
internal fun AccountsDetailPane(
    navigator: Navigator,
    detail: AccountsDetail,
    card: MtCardState<AccountsDetail>,
    slots: AccountsSlots,
) {
    val back: AccountsDetail? = when (detail) {
        is AccountsDetail.Edit, is AccountsDetail.Goal, is AccountsDetail.GoalForm, is AccountsDetail.Split,
        is AccountsDetail.TakeBack,
        -> detail.accountId?.let { AccountsDetail.Card(it) }
        is AccountsDetail.Debt -> detail.payeeId?.let { AccountsDetail.Person(it) }
        is AccountsDetail.Card, is AccountsDetail.New, is AccountsDetail.Person -> null
    }
    val onClose: () -> Unit = { card.replace(back) }
    when (detail) {
        is AccountsDetail.Card -> AccountCard(detail.accountId, slots, navigator, onShow = { card.show(it) }, onClose = onClose)
        is AccountsDetail.Edit -> EditAccountCard(
            detail.accountId,
            onClose = onClose,
            onSaved = { card.replace(AccountsDetail.Card(detail.accountId)) },
            onGone = { card.replace(null) },
        )
        is AccountsDetail.New -> NewAccountCard(
            detail.type,
            onClose = onClose,
            onCreated = { card.replace(AccountsDetail.Card(it)) },
        )
        is AccountsDetail.Goal -> GoalCard(detail.accountId, detail.goalId, onShow = { card.show(it) }, onClose = onClose)
        is AccountsDetail.GoalForm -> GoalFormCard(detail.accountId, detail.goalId, onClose)
        is AccountsDetail.Split -> GoalSplitCard(detail.accountId, detail.source, onClose)
        is AccountsDetail.TakeBack -> GoalTakeBackCard(detail.accountId, onClose)
        is AccountsDetail.Person -> slots.person(
            detail.payeeId,
            onClose,
            { card.replace(null) },
            { kind -> card.show(AccountsDetail.Debt(detail.payeeId, kind)) },
        )
        is AccountsDetail.Debt -> slots.debt(detail.payeeId, detail.kind, onClose) { saved ->
            card.replace(saved?.let { AccountsDetail.Person(it) })
        }
    }
}
