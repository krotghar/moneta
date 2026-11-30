package app.moneytracker.core.model.common

import kotlin.uuid.Uuid

fun interface IdGenerator {
    fun newId(): Uuid
}

fun interface AuthorProvider {
    fun currentAuthorId(): AuthorId
}
