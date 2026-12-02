package app.moneytracker.feature.categories.di

import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.feature.categories.logic.CategorySegment
import app.moneytracker.feature.categories.state.CategoriesViewModel
import app.moneytracker.feature.categories.state.CategoryEditorViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val categoriesModule: Module = module {
    viewModel { (segment: CategorySegment) -> CategoriesViewModel(get(), get(), get(), segment) }
    viewModel { (categoryId: CategoryId?, presetParent: CategoryId?, presetKind: CategoryKind?) ->
        CategoryEditorViewModel(get(), get(), get(), categoryId, presetParent, presetKind)
    }
}
