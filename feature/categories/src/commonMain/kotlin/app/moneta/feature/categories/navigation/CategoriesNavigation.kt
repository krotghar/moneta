package app.moneta.feature.categories.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.designsystem.component.MtSectionHeader
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.text.SectionName
import app.moneta.core.model.category.CategoryId
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.CategoryEditorRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.PayeesRoute
import app.moneta.core.navigation.TagsRoute
import app.moneta.feature.categories.logic.CategorySegment
import app.moneta.feature.categories.ui.CategoriesScreen
import app.moneta.feature.categories.ui.CategoryEditorScreen
import app.moneta.feature.categories.ui.PayeesScreen
import app.moneta.feature.categories.wide.CategoriesSection
import app.moneta.feature.categories.wide.PayeesSection
import kotlin.uuid.Uuid

fun NavGraphBuilder.categoriesGraph(navigator: Navigator) {
    composable<CategoriesRoute> { Categories(navigator, CategorySegment.Expenses) }
    composable<TagsRoute> { Categories(navigator, CategorySegment.Tags) }
    composable<CategoryEditorRoute> { entry ->
        val route = entry.toRoute<CategoryEditorRoute>()
        if (isWideLayout()) {
            CategoriesSection(wideHeader(CATEGORIES_TITLE, navigator), start = route, onStartClosed = navigator::navigateBack)
        } else {
            CategoryEditorScreen(
                categoryId = route.categoryId?.let { CategoryId(Uuid.parse(it)) },
                onBack = navigator::navigateBack,
            )
        }
    }
    composable<PayeesRoute> {
        if (isWideLayout()) {
            PayeesSection(wideHeader("Получатели", navigator))
        } else {
            PayeesScreen(onBack = navigator::navigateBack)
        }
    }
}

private val CATEGORIES_TITLE = SectionName.Categories.title

@Composable
private fun Categories(navigator: Navigator, segment: CategorySegment) {
    if (isWideLayout()) {
        CategoriesSection(wideHeader(CATEGORIES_TITLE, navigator))
    } else {
        CategoriesScreen(
            initialSegment = segment,
            onBack = navigator::navigateBack,
            onOpenCategory = { navigator.navigateTo(CategoryEditorRoute(it.value.toString())) },
        )
    }
}

/** The header of a section a route opened by itself, outside «Ещё». */
private fun wideHeader(title: String, navigator: Navigator): MtSectionHeaderSlot = { actions ->
    MtSectionHeader(title, onBack = navigator::navigateBack, actions = actions)
}
