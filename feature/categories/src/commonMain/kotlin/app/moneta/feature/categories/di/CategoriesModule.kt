package app.moneta.feature.categories.di

import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.RateConverter
import app.moneta.feature.categories.logic.CategorySegment
import app.moneta.feature.categories.state.CategoriesViewModel
import app.moneta.feature.categories.state.CategoryEditorViewModel
import app.moneta.feature.categories.state.DirectoryEdits
import app.moneta.feature.categories.state.DirectoryViewModel
import app.moneta.feature.categories.state.PayeeNameViewModel
import app.moneta.feature.categories.state.PayeeTableViewModel
import app.moneta.feature.categories.state.PayeesViewModel
import app.moneta.feature.categories.state.TagEditorViewModel
import app.moneta.feature.categories.state.observePayeeSpending
import kotlinx.coroutines.flow.flowOf
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val categoriesModule: Module = module {
    single {
        DirectoryEdits(get(), get(), get(), getOrNull<UndoHistory>() ?: UndoHistory(), getOrNull<EnvelopeRelease>() ?: EnvelopeRelease.None)
    }
    viewModel { (segment: CategorySegment) -> CategoriesViewModel(get(), get(), get(), segment) }
    viewModel { PayeesViewModel(get(), get(), get(), get()) }
    viewModel { DirectoryViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel {
        val rates = getOrNull<RateConverter>()
        val spending = if (rates == null) flowOf(null) else observePayeeSpending(get(), get(), get(), rates, get())
        PayeeTableViewModel(get(), get(), get(), get(), spending, get(), get())
    }
    viewModel { (id: PayeeId) -> PayeeNameViewModel(get(), id) }
    viewModel { (tagId: TagId?) -> TagEditorViewModel(get(), tagId, get()) }
    viewModel { (categoryId: CategoryId?, presetParent: CategoryId?, presetKind: CategoryKind?) ->
        CategoryEditorViewModel(
            get(), get(), get(), categoryId, presetParent, presetKind, getOrNull<EnvelopeRelease>() ?: EnvelopeRelease.None, get(),
        )
    }
}
