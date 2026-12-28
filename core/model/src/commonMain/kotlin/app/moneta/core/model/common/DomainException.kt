package app.moneta.core.model.common

sealed class DomainException(message: String) : RuntimeException(message) {
    open class NotFound(entity: String, id: String) : DomainException("$entity not found: $id")

    /** The payee is deleted or merged into another one, perhaps by another device while a form was open. */
    class PayeeGone(id: String) : NotFound("Payee", id)
    class InvalidInput(reason: String) : DomainException(reason)
    open class Conflict(reason: String) : DomainException(reason)

    /** A deleted record cannot come back: a live one is already called [name]. */
    class NameTaken(val name: String) : Conflict("Name is taken by a live record: $name")
}
