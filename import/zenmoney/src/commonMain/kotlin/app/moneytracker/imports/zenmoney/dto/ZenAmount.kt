package app.moneytracker.imports.zenmoney.dto

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

@Serializable(with = ZenAmountSerializer::class)
@JvmInline
value class ZenAmount(val literal: String)

@OptIn(ExperimentalSerializationApi::class)
object ZenAmountSerializer : KSerializer<ZenAmount> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ZenAmount", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ZenAmount {
        val jsonDecoder = decoder as? JsonDecoder ?: throw SerializationException("ZenAmount reads only JSON")
        val element = jsonDecoder.decodeJsonElement()
        if (element !is JsonPrimitive) throw SerializationException("Amount must be a JSON primitive")
        return ZenAmount(element.content)
    }

    override fun serialize(encoder: Encoder, value: ZenAmount) {
        val jsonEncoder = encoder as? JsonEncoder ?: throw SerializationException("ZenAmount writes only JSON")
        jsonEncoder.encodeJsonElement(JsonUnquotedLiteral(value.literal))
    }
}
