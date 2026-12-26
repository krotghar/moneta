package app.moneta.feature.categories.di

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.RateConverter
import app.moneta.feature.categories.logic.CategorySegment
import app.moneta.feature.categories.state.CategoriesViewModel
import app.moneta.feature.categories.state.CategoryEditorViewModel
import app.moneta.feature.categories.state.PayeesViewModel
import app.moneta.feature.categories.state.TagEditorViewModel
import app.moneta.feature.categories.state.observePayeeSpending
import kotlinx.coroutines.flow.flowOf
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val categoriesModule: Module = module {
    viewModel { (segment: CategorySegment) -> CategoriesViewModel(get(), get(), get(), segment) }
    viewModel {
        val rates = getOrNull<RateConverter>()
        val spending = if (rates == null) flowOf(null) else observePayeeSpending(get(), get(), get(), rates, get())
        PayeesViewModel(get(), get(), get(), get(), spending)
    }
    viewModel { (tagId: TagId?) -> TagEditorViewModel(get(), tagId) }
    viewModel { (categoryId: CategoryId?, presetParent: CategoryId?, presetKind: CategoryKind?) ->
        CategoryEditorViewModel(get(), get(), get(), categoryId, presetParent, presetKind, getOrNull<EnvelopeRelease>() ?: EnvelopeRelease.None)
    }
}
