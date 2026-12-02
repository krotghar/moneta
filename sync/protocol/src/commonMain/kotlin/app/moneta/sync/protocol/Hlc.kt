package app.moneta.sync.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

private const val WALL_DIGITS = 13
private const val COUNTER_DIGITS = 4
private const val MAX_WALL = 9_999_999_999_999L
private const val MAX_COUNTER = 0xFFFF
private val NODE_REGEX = Regex("[A-Za-z0-9-]+")

/** Гибридная логическая метка времени поля: `(wallMillis, counter, node)`, сравнение по кортежу. */
@Serializable(with = HlcSerializer::class)
data class Hlc(val wallMillis: Long, val counter: Int, val node: String) : Comparable<Hlc> {

    init {
        require(wallMillis in 0..MAX_WALL) { "Hlc wall out of range: $wallMillis" }
        require(counter in 0..MAX_COUNTER) { "Hlc counter out of range: $counter" }
        require(NODE_REGEX.matches(node)) { "Hlc node must match [A-Za-z0-9-]+" }
    }

    override fun compareTo(other: Hlc): Int {
        val byWall = wallMillis.compareTo(other.wallMillis)
        if (byWall != 0) return byWall
        val byCounter = counter.compareTo(other.counter)
        if (byCounter != 0) return byCounter
        return node.compareTo(other.node)
    }

    /** `"<wall 13 цифр>-<counter 4 hex>-<node>"`: лексикографический порядок строк совпадает с [compareTo]. */
    override fun toString(): String =
        wallMillis.toString().padStart(WALL_DIGITS, '0') + "-" +
            counter.toString(16).padStart(COUNTER_DIGITS, '0') + "-" + node

    companion object {
        fun parse(text: String): Hlc {
            val nodeStart = WALL_DIGITS + 1 + COUNTER_DIGITS + 1
            require(text.length > nodeStart && text[WALL_DIGITS] == '-' && text[nodeStart - 1] == '-') {
                "Malformed Hlc: $text"
            }
            val wallText = text.substring(0, WALL_DIGITS)
            val counterText = text.substring(WALL_DIGITS + 1, nodeStart - 1)
            require(wallText.all { it in '0'..'9' } && counterText.all { it in '0'..'9' || it in 'a'..'f' }) {
                "Malformed Hlc: $text"
            }
            return Hlc(wallText.toLong(), counterText.toInt(16), text.substring(nodeStart))
        }
    }
}

object HlcSerializer : KSerializer<Hlc> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("app.moneta.sync.protocol.Hlc", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Hlc) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Hlc =
        try {
            Hlc.parse(decoder.decodeString())
        } catch (e: IllegalArgumentException) {
            throw SerializationException(e.message, e)
        }
}

/** Часы устройства. Состояние только внутри экземпляра; потокобезопасность — на вызывающем. */
class HlcClock(private val node: String, private val wall: () -> Long) {
    private var lastWall = 0L
    private var lastCounter = 0

    fun now(): Hlc {
        val physical = wall()
        if (physical > lastWall) {
            lastWall = physical
            lastCounter = 0
        } else if (lastCounter < MAX_COUNTER) {
            lastCounter += 1
        } else {
            lastWall += 1
            lastCounter = 0
        }
        return Hlc(lastWall, lastCounter, node)
    }

    /** Сдвигает состояние вперёд до чужой метки, чтобы следующий [now] был строго больше неё. */
    fun receive(remote: Hlc) {
        if (remote.wallMillis > lastWall || (remote.wallMillis == lastWall && remote.counter > lastCounter)) {
            lastWall = remote.wallMillis
            lastCounter = remote.counter
        }
    }
}
