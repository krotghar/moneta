package app.moneta.connector.tool

import app.moneta.core.model.common.IdGenerator
import kotlin.uuid.Uuid

/** Случайные id, кроме одного заданного для записи, создаваемой по `request_id`. */
internal class RequestIdGenerator : IdGenerator {
    private var next: Uuid? = null

    override fun newId(): Uuid = next?.also { next = null } ?: Uuid.random()

    suspend fun <T> withNext(id: Uuid, block: suspend () -> T): T {
        next = id
        return try {
            block()
        } finally {
            next = null
        }
    }
}
