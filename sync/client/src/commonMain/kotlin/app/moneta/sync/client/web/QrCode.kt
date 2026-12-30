package app.moneta.sync.client.web

/** A QR code of a short text (ISO/IEC 18004): byte mode, error correction M, versions 1–6. [size] modules a side. */
class QrCode private constructor(val size: Int, private val dark: BooleanArray) {

    fun isDark(x: Int, y: Int): Boolean = dark[y * size + x]

    /** Data codewords of a block, blocks, correction codewords of a block, the centre of the alignment pattern. */
    private class Version(val number: Int, val data: Int, val blocks: Int, val correction: Int, val alignment: Int?) {
        val size = 17 + 4 * number

        /** Less the mode and the length: 12 bits, rounded up. */
        val capacity = data * blocks - 2
    }

    private class Grid(val version: Version) {
        val size = version.size
        val dark = BooleanArray(size * size)
        val reserved = BooleanArray(size * size)

        fun set(x: Int, y: Int, value: Boolean) {
            dark[y * size + x] = value
            reserved[y * size + x] = true
        }

        fun drawPatterns() {
            for (i in 0 until size) {
                set(6, i, i % 2 == 0)
                set(i, 6, i % 2 == 0)
            }
            for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
                for (dy in -4..4) for (dx in -4..4) {
                    val x = cx + dx
                    val y = cy + dy
                    val ring = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    if (x in 0 until size && y in 0 until size) set(x, y, ring != 2 && ring != 4)
                }
            }
            version.alignment?.let { c ->
                for (dy in -2..2) for (dx in -2..2) set(c + dx, c + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
            }
            drawFormat(0)
        }

        /** The level M (bits `00`) and the mask, twice, with BCH correction. */
        fun drawFormat(mask: Int) {
            var rest = mask
            repeat(10) { rest = (rest shl 1) xor ((rest ushr 9) * 0x537) }
            val bits = (mask shl 10 or rest) xor 0x5412
            fun bit(i: Int) = bits ushr i and 1 != 0
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6))
            set(8, 8, bit(7))
            set(7, 8, bit(8))
            for (i in 9..14) set(14 - i, 8, bit(i))
            for (i in 0..7) set(size - 1 - i, 8, bit(i))
            for (i in 8..14) set(8, size - 15 + i, bit(i))
            set(8, size - 8, true)
        }

        /** Two columns at a time from the right, up and down by turns, past the vertical timing column. */
        fun drawData(codewords: IntArray) {
            var i = 0
            for (pair in 0 until (size - 1) / 2) {
                val right = (size - 1 - 2 * pair).let { if (it <= 6) it - 1 else it }
                for (step in 0 until size) {
                    val y = if (pair % 2 == 0) size - 1 - step else step
                    for (x in listOf(right, right - 1)) {
                        if (reserved[y * size + x]) continue
                        dark[y * size + x] = i < codewords.size * 8 && codewords[i / 8] ushr (7 - i % 8) and 1 != 0
                        i++
                    }
                }
            }
        }

        fun applyMask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                if (!reserved[y * size + x] && isMasked(mask, x, y)) dark[y * size + x] = !dark[y * size + x]
            }
        }

        private fun isMasked(mask: Int, x: Int, y: Int): Boolean = when (mask) {
            0 -> (x + y) % 2 == 0
            1 -> y % 2 == 0
            2 -> x % 3 == 0
            3 -> (x + y) % 3 == 0
            4 -> (x / 3 + y / 2) % 2 == 0
            5 -> x * y % 2 + x * y % 3 == 0
            6 -> (x * y % 2 + x * y % 3) % 2 == 0
            else -> ((x + y) % 2 + x * y % 3) % 2 == 0
        }

        /** How hard the picture is to read: long runs, blocks, look-alikes of the finder pattern, uneven colour. */
        fun penalty(): Int {
            var result = 0
            val lines = (0 until size).flatMap { i -> listOf(List(size) { dark[i * size + it] }, List(size) { dark[it * size + i] }) }
            for (line in lines) {
                var run = 0
                for (i in line.indices) {
                    run = if (i > 0 && line[i] == line[i - 1]) run + 1 else 1
                    if (run == 5) result += 3 else if (run > 5) result++
                }
                for (i in 0..size - 11) {
                    if ((0..10).all { line[i + it] == FINDER_LIKE[it] } || (0..10).all { line[i + it] == FINDER_LIKE[10 - it] }) result += 40
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val color = dark[y * size + x]
                if (color == dark[y * size + x + 1] && color == dark[(y + 1) * size + x] && color == dark[(y + 1) * size + x + 1]) result += 3
            }
            val percent = dark.count { it } * 100 / (size * size)
            return result + kotlin.math.abs(percent - 50) / 5 * 10
        }
    }

    companion object {
        private val VERSIONS = listOf(
            Version(1, 16, 1, 10, null),
            Version(2, 28, 1, 16, 18),
            Version(3, 44, 1, 26, 22),
            Version(4, 32, 2, 18, 26),
            Version(5, 43, 2, 24, 30),
            Version(6, 27, 4, 16, 34),
        )
        private val FINDER_LIKE = listOf(true, false, true, true, true, false, true, false, false, false, false)

        /** `null` — [text] is longer than 106 bytes. */
        fun of(text: String): QrCode? {
            val bytes = text.encodeToByteArray()
            val version = VERSIONS.firstOrNull { bytes.size <= it.capacity } ?: return null
            val codewords = interleave(version, dataCodewords(bytes, version.data * version.blocks))
            val grids = (0..7).map { mask ->
                Grid(version).apply {
                    drawPatterns()
                    drawData(codewords)
                    applyMask(mask)
                    drawFormat(mask)
                }
            }
            return QrCode(version.size, grids.minBy { it.penalty() }.dark)
        }

        private fun dataCodewords(bytes: ByteArray, count: Int): IntArray {
            val bits = ArrayList<Boolean>(count * 8)
            fun put(value: Int, length: Int) {
                for (i in length - 1 downTo 0) bits += value ushr i and 1 != 0
            }
            put(0b0100, 4)
            put(bytes.size, 8)
            bytes.forEach { put(it.toInt() and 0xFF, 8) }
            put(0, 4)
            return IntArray(count) { i ->
                if (i * 8 < bits.size) {
                    (0..7).fold(0) { value, bit -> value shl 1 or if (bits[i * 8 + bit]) 1 else 0 }
                } else if ((i - bits.size / 8) % 2 == 0) {
                    0xEC
                } else {
                    0x11
                }
            }
        }

        private fun interleave(version: Version, data: IntArray): IntArray {
            val blocks = List(version.blocks) { data.copyOfRange(it * version.data, (it + 1) * version.data) }
            val corrections = blocks.map { correction(it, version.correction) }
            return ((0 until version.data).flatMap { i -> blocks.map { it[i] } } +
                (0 until version.correction).flatMap { i -> corrections.map { it[i] } }).toIntArray()
        }

        /** Reed–Solomon over GF(256) with the polynomial 0x11D. */
        private fun correction(data: IntArray, count: Int): IntArray {
            val divisor = IntArray(count).also { it[count - 1] = 1 }
            var root = 1
            repeat(count) {
                for (i in divisor.indices) divisor[i] = multiply(divisor[i], root) xor (divisor.getOrNull(i + 1) ?: 0)
                root = multiply(root, 2)
            }
            var rest = IntArray(count)
            for (value in data) {
                val factor = value xor rest[0]
                rest = IntArray(count) { (rest.getOrNull(it + 1) ?: 0) xor multiply(divisor[it], factor) }
            }
            return rest
        }

        private fun multiply(a: Int, b: Int): Int {
            var result = 0
            for (i in 7 downTo 0) {
                result = result shl 1 xor (result ushr 7) * 0x11D
                result = result xor (b ushr i and 1) * a
            }
            return result
        }
    }
}
