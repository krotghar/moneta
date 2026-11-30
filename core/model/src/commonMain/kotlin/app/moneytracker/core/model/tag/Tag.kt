package app.moneytracker.core.model.tag

import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.RecordMeta
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class TagId(val value: Uuid)

data class TagInput(val name: String, val archived: Boolean) {
    init {
        if (name.trim().isEmpty()) throw DomainException.InvalidInput("Tag name must not be blank")
    }
}

data class Tag(
    val id: TagId,
    val name: String,
    val archived: Boolean,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
)
