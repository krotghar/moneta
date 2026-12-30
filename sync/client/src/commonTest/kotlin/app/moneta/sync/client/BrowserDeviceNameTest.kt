package app.moneta.sync.client

import app.moneta.sync.client.web.browserDeviceName
import app.moneta.sync.client.web.formatWebCode
import kotlin.test.Test
import kotlin.test.assertEquals

class BrowserDeviceNameTest {

    @Test
    fun `WHEN common user agents EXPECT browser and system`() {
        // Prepare
        val agents = listOf(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Safari/605.1.15",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/131.0 Mobile/15E148 Safari/604.1",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0",
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            "curl/8.0",
        )

        // Do
        val actual = agents.map(::browserDeviceName)

        // Check
        val expected = listOf(
            "Chrome · macOS", "Safari · macOS", "Safari · iPhone", "Chrome · iPhone", "Firefox · Windows", "Edge · Windows",
            "Chrome · Android", "Браузер",
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a six character code EXPECT two halves`() {
        // Do
        val actual = formatWebCode("ABC123")

        // Check
        assertEquals("ABC 123", actual)
    }
}
