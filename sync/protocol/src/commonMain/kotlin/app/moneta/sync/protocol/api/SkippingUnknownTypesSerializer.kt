package app.moneta.sync.protocol.api

import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Список записей, в котором записи неизвестного клиенту [EntityType] пропускаются: новый сервер с новым типом
 * не должен ронять разбор pull у старого клиента. Остальные ошибки разбора не скрываются.
 */
object SkippingUnknownTypesSerializer : KnownTypesSerializer(EntityType.entries.map { it.name }.toSet())

/** Пропускает записи с типом не из [known]; отдельно от объекта — чтобы тест разобрал ответ набором типов старого клиента. */
open class KnownTypesSerializer(private val known: Set<String>) : KSerializer<List<SyncRecord>> {
    private val delegate = ListSerializer(SyncRecord.serializer())

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: List<SyncRecord>) = delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<SyncRecord> {
        val json = (decoder as JsonDecoder)
        return json.decodeJsonElement().jsonArray
            .filter { it.jsonObject["type"]?.jsonPrimitive?.content in known }
            .map { json.json.decodeFromJsonElement(SyncRecord.serializer(), it) }
    }
}
