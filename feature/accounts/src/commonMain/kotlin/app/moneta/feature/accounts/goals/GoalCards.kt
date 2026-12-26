package app.moneta.feature.accounts.goals

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.feature.accounts.list.AccountsDetail

@Composable
internal fun GoalCard(accountId: String, goalId: String, onShow: (AccountsDetail) -> Unit, onClose: () -> Unit) {
    Column {
        MtCardHeader("Цель", onClose)
        Text("…")
    }
}

@Composable
internal fun GoalFormCard(accountId: String, goalId: String?, onClose: () -> Unit) {
    Column {
        MtCardHeader("Цель", onClose)
        Text("…")
    }
}

@Composable
internal fun GoalSplitCard(accountId: String, source: String?, onClose: () -> Unit) {
    Column {
        MtCardHeader("Разложить по целям", onClose)
        Text("…")
    }
}

@Composable
internal fun GoalTakeBackCard(accountId: String, onClose: () -> Unit) {
    Column {
        MtCardHeader("Убрать из целей", onClose)
        Text("…")
    }
}
