package app.moneta.feature.debts.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.navigation.DebtPersonRoute
import app.moneta.core.navigation.DebtsRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.debts.list.DebtsScreen
import app.moneta.feature.debts.person.DebtPersonScreen

fun NavGraphBuilder.debtsGraph(navigator: Navigator) {
    composable<DebtsRoute> { DebtsScreen(navigator) }
    composable<DebtPersonRoute> { entry -> DebtPersonScreen(navigator, entry.toRoute<DebtPersonRoute>().payeeId) }
}
