package app.moneytracker.feature.imports.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.ImportRoute
import app.moneytracker.core.navigation.ImportRulesRoute
import app.moneytracker.feature.imports.stub.ImportStubScreen

fun NavGraphBuilder.importGraph(navigator: Navigator) {
    composable<ImportRoute> {
        ImportStubScreen(
            title = "Импорт из Дзен-мани",
            details = "ImportRoute",
            actions = listOf(
                "Выбор правил" to { navigator.navigateTo(ImportRulesRoute) },
            ),
            onBack = navigator::navigateBack,
        )
    }
    composable<ImportRulesRoute> {
        ImportStubScreen(
            title = "Выбор регулярных правил",
            details = "ImportRulesRoute",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
}
