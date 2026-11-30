package app.moneytracker.feature.operations.picker.di

import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.feature.operations.picker.CategoryAllViewModel
import app.moneytracker.feature.operations.picker.CategoryPickMode
import app.moneytracker.feature.operations.picker.PayeePickerViewModel
import app.moneytracker.feature.operations.picker.TagPickerViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val pickerModule: Module = module {
    viewModel { (mode: CategoryPickMode) -> CategoryAllViewModel(get(), mode) }
    viewModel { (kind: OperationKind) -> PayeePickerViewModel(get(), get(), get(), get(), kind) }
    viewModel { (initial: Set<TagId>) -> TagPickerViewModel(get(), get(), initial) }
}
