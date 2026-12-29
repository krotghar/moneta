package app.moneta.sync.client

import app.moneta.sync.client.web.QrCode
import kotlin.test.Test
import kotlin.test.assertEquals

class QrCodeTest {
    @Test
    fun dump() {
        val dir = java.io.File(System.getenv("QR_DUMP") ?: return)
        for (n in listOf(1, 13, 14, 15, 26, 27, 42, 43, 62, 63, 84, 85, 106)) {
            val text = ("https://example.invalid/weblogin#c=ABC234" + "x".repeat(106)).take(n)
            val qr = QrCode.of(text)!!
            java.io.File(dir, "$n.txt").writeText(text + "\n" + (0 until qr.size).joinToString("\n") { y -> (0 until qr.size).joinToString("") { x -> if (qr.isDark(x, y)) "#" else "." } })
        }
    }
}
