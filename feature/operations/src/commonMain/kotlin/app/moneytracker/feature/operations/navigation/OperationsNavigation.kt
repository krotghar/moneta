package app.moneytracker.feature.operations.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.core.navigation.OperationsRoute
import app.moneytracker.feature.operations.stub.OperationsStubScreen

fun NavGraphBuilder.operationsGraph(navigator: Navigator) {
    composable<OperationsRoute> {
        OperationsStubScreen(
            title = "Операции",
            details = "OperationsRoute",
            actions = listOf(
                "Новая операция" to { navigator.navigateTo(OperationEditorRoute()) },
                "Редактировать (заглушка)" to { navigator.navigateTo(OperationEditorRoute("stub-operation")) },
            ),
            onBack = navigator::navigateBack,
        )
    }
    composable<OperationEditorRoute> { entry ->
        val route = entry.toRoute<OperationEditorRoute>()
        OperationsStubScreen(
            title = "Редактор операции",
            details = "operationId = ${route.operationId}",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
}
