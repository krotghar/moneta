package app.moneta.core.database.internal

import app.moneta.core.model.common.IdGenerator
import kotlin.uuid.Uuid

internal object RandomIdGenerator : IdGenerator {
    override fun newId(): Uuid = Uuid.random()
}
