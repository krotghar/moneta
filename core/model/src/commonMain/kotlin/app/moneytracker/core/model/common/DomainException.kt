package app.moneytracker.core.model.common

sealed class DomainException(message: String) : RuntimeException(message) {
    class NotFound(entity: String, id: String) : DomainException("$entity not found: $id")
    class InvalidInput(reason: String) : DomainException(reason)
    class Conflict(reason: String) : DomainException(reason)
}
