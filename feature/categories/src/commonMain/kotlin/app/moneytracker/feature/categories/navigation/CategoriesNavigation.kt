package app.moneytracker.feature.categories.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.navigation.CategoriesRoute
import app.moneytracker.core.navigation.CategoryEditorRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.PayeesRoute
import app.moneytracker.core.navigation.TagsRoute
import app.moneytracker.feature.categories.logic.CategorySegment
import app.moneytracker.feature.categories.ui.CategoriesScreen
import app.moneytracker.feature.categories.ui.CategoryEditorScreen
import kotlin.uuid.Uuid

fun NavGraphBuilder.categoriesGraph(navigator: Navigator) {
    composable<CategoriesRoute> {
        CategoriesScreen(
            initialSegment = CategorySegment.Expenses,
            onBack = navigator::navigateBack,
            onOpenCategory = { navigator.navigateTo(CategoryEditorRoute(it.value.toString())) },
        )
    }
    composable<TagsRoute> {
        CategoriesScreen(
            initialSegment = CategorySegment.Tags,
            onBack = navigator::navigateBack,
            onOpenCategory = { navigator.navigateTo(CategoryEditorRoute(it.value.toString())) },
        )
    }
    composable<CategoryEditorRoute> { entry ->
        val route = entry.toRoute<CategoryEditorRoute>()
        CategoryEditorScreen(
            categoryId = route.categoryId?.let { CategoryId(Uuid.parse(it)) },
            onBack = navigator::navigateBack,
        )
    }
    composable<PayeesRoute> {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Получатели")
            Text("Экран управления получателями появится позже")
            MtButton("Назад", navigator::navigateBack, variant = ButtonVariant.Text)
        }
    }
}
