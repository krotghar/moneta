package app.moneytracker.core.database.internal

import app.moneytracker.core.model.common.IdGenerator
import kotlin.uuid.Uuid

internal object RandomIdGenerator : IdGenerator {
    override fun newId(): Uuid = Uuid.random()
}
