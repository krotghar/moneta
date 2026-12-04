package app.moneta.feature.operations.picker.di

import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.PayeePickerArgs
import app.moneta.feature.operations.picker.PayeePickerViewModel
import app.moneta.feature.operations.picker.TagPickerViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val pickerModule: Module = module {
    viewModel { (mode: CategoryPickMode) -> CategoryAllViewModel(get(), mode) }
    viewModel { (args: PayeePickerArgs) -> PayeePickerViewModel(get(), get(), get(), get(), args.kind, args.categoryId) }
    viewModel { (initial: Set<TagId>) -> TagPickerViewModel(get(), get(), initial) }
}
