package app.moneytracker.feature.categories.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.CategoriesRoute
import app.moneytracker.core.navigation.CategoryEditorRoute
import app.moneytracker.core.navigation.PayeesRoute
import app.moneytracker.core.navigation.TagsRoute
import app.moneytracker.feature.categories.stub.CategoriesStubScreen

fun NavGraphBuilder.categoriesGraph(navigator: Navigator) {
    composable<CategoriesRoute> {
        CategoriesStubScreen(
            title = "Категории",
            details = "CategoriesRoute",
            actions = listOf(
                "Новая категория" to { navigator.navigateTo(CategoryEditorRoute()) },
                "Редактировать категорию (заглушка)" to { navigator.navigateTo(CategoryEditorRoute("stub-category")) },
                "Получатели" to { navigator.navigateTo(PayeesRoute) },
                "Метки" to { navigator.navigateTo(TagsRoute) },
            ),
            onBack = navigator::navigateBack,
        )
    }
    composable<CategoryEditorRoute> { entry ->
        val route = entry.toRoute<CategoryEditorRoute>()
        CategoriesStubScreen(
            title = "Редактор категории",
            details = "categoryId = ${route.categoryId}",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
    composable<PayeesRoute> {
        CategoriesStubScreen(
            title = "Получатели",
            details = "PayeesRoute",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
    composable<TagsRoute> {
        CategoriesStubScreen(
            title = "Метки",
            details = "TagsRoute",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
}
