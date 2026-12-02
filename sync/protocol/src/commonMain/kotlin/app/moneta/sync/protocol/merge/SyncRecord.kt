package app.moneta.sync.protocol.merge

import app.moneta.sync.protocol.Hlc
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Значение поля [v] и метка его последней правки [t]. */
@Serializable
data class FieldValue(val v: JsonElement, val t: Hlc)

/**
 * Запись для обмена. [revision] приходит только в pull. [createdAt] и [authorId] обязательны,
 * пока записи нет на сервере, дальше сервер их не меняет.
 */
@Serializable
data class SyncRecord(
    val type: EntityType,
    val id: String,
    val fields: Map<String, FieldValue>,
    val createdAt: Long? = null,
    val authorId: String? = null,
    val revision: Long? = null,
)

/** Поле, через которое выражаются удаление (момент, epoch millis) и восстановление (`null`). */
const val DELETED_AT = "deletedAt"
