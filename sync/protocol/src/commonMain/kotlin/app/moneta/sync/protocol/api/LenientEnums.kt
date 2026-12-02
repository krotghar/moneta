package app.moneta.sync.protocol.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Enum из ответа сервера: незнакомое имя разбирается как [fallback], а не роняет разбор у старого клиента. */
open class LenientEnumSerializer<E : Enum<E>>(
    serialName: String,
    private val values: List<E>,
    private val fallback: E,
) : KSerializer<E> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(serialName, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: E) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): E {
        val name = decoder.decodeString()
        return values.firstOrNull { it.name == name } ?: fallback
    }
}

object RoleSerializer : LenientEnumSerializer<Role>("app.moneta.sync.protocol.api.Role", Role.entries, Role.UNKNOWN)

object RejectReasonSerializer :
    LenientEnumSerializer<RejectReason>("app.moneta.sync.protocol.api.RejectReason", RejectReason.entries, RejectReason.UNKNOWN)

object OfficialRateSourceSerializer : LenientEnumSerializer<OfficialRateSource>(
    "app.moneta.sync.protocol.api.OfficialRateSource", OfficialRateSource.entries, OfficialRateSource.UNKNOWN,
)
