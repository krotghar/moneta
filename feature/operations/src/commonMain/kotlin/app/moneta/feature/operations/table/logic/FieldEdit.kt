package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate

/** A new value of one field of an operation. */
internal sealed interface FieldEdit {
    val field: EditField

    data class SetCategory(val id: CategoryId?) : FieldEdit {
        override val field: EditField get() = EditField.Category
    }

    data class SetPayee(val id: PayeeId?) : FieldEdit {
        override val field: EditField get() = EditField.Payee
    }

    data class SetComment(val text: String?) : FieldEdit {
        override val field: EditField get() = EditField.Comment
    }

    data class SetAmount(val minor: Long) : FieldEdit {
        override val field: EditField get() = EditField.Amount
    }

    data class SetDate(val date: LocalDate) : FieldEdit {
        override val field: EditField get() = EditField.Date
    }

    data class SetAccount(val id: AccountId) : FieldEdit {
        override val field: EditField get() = EditField.Account
    }

    /** One tag put on or taken off; the other tags are not named, so they stay. */
    data class SetTag(val id: TagId, val on: Boolean) : FieldEdit {
        override val field: EditField get() = EditField.Tags
    }
}

/** What the user typed as the entry form would keep it. */
internal fun FieldEdit.normalized(): FieldEdit =
    if (this is FieldEdit.SetComment) FieldEdit.SetComment(text?.trim()?.ifEmpty { null }) else this

/** The present value of the field [edit] changes. */
internal fun Operation.current(edit: FieldEdit): FieldEdit = when (edit) {
    is FieldEdit.SetCategory -> FieldEdit.SetCategory(details.categoryId())
    is FieldEdit.SetPayee -> FieldEdit.SetPayee(details.payeeId())
    is FieldEdit.SetComment -> FieldEdit.SetComment(comment)
    is FieldEdit.SetAmount -> FieldEdit.SetAmount(details.primaryMinor())
    is FieldEdit.SetDate -> FieldEdit.SetDate(date)
    is FieldEdit.SetAccount -> FieldEdit.SetAccount(details.primaryAccountId())
    is FieldEdit.SetTag -> FieldEdit.SetTag(edit.id, edit.id in tagIds)
}

/** The operation with the one field changed. Only for a field [EditRules] allows. */
internal fun Operation.with(edit: FieldEdit): OperationInput {
    val same = OperationInput(date, details, comment, tagIds)
    return when (edit) {
        is FieldEdit.SetCategory -> same.copy(details = details.withCategory(edit.id))
        is FieldEdit.SetPayee -> same.copy(details = details.withPayee(edit.id))
        is FieldEdit.SetComment -> same.copy(comment = edit.text)
        is FieldEdit.SetAmount -> same.copy(details = details.withAmount(edit.minor))
        is FieldEdit.SetDate -> same.copy(date = edit.date)
        is FieldEdit.SetAccount -> same.copy(details = details.withAccount(edit.id))
        is FieldEdit.SetTag -> same.copy(tagIds = if (edit.on) tagIds + edit.id else tagIds - edit.id)
    }
}

internal fun OperationDetails.primaryMinor(): Long = when (this) {
    is OperationDetails.Expense -> amountMinor
    is OperationDetails.Income -> amountMinor
    is OperationDetails.Transfer -> fromAmountMinor
    is OperationDetails.Debt -> amountMinor
}

private fun OperationDetails.withCategory(id: CategoryId?): OperationDetails = when (this) {
    is OperationDetails.Expense -> copy(categoryId = id)
    is OperationDetails.Income -> copy(categoryId = id)
    is OperationDetails.Transfer -> copy(categoryId = id)
    is OperationDetails.Debt -> copy(categoryId = id)
}

private fun OperationDetails.withPayee(id: PayeeId?): OperationDetails = when (this) {
    is OperationDetails.Expense -> copy(payeeId = id)
    is OperationDetails.Income -> copy(payeeId = id)
    is OperationDetails.Transfer, is OperationDetails.Debt -> onlyInForm()
}

private fun OperationDetails.withAmount(minor: Long): OperationDetails = when (this) {
    is OperationDetails.Expense -> copy(amountMinor = minor)
    is OperationDetails.Income -> copy(amountMinor = minor)
    is OperationDetails.Transfer, is OperationDetails.Debt -> onlyInForm()
}

private fun OperationDetails.withAccount(id: AccountId): OperationDetails = when (this) {
    is OperationDetails.Expense -> copy(accountId = id)
    is OperationDetails.Income -> copy(accountId = id)
    is OperationDetails.Transfer, is OperationDetails.Debt -> onlyInForm()
}

private fun OperationDetails.onlyInForm(): Nothing = error("Only the entry form changes this field of a $kind")
