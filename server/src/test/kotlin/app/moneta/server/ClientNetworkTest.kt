package app.moneta.server

import kotlin.test.Test
import kotlin.test.assertEquals

class ClientNetworkTest {

    @Test
    fun `WHEN an address is turned into a limit key EXPECT IPv4 as is and IPv6 by its network`() {
        // Do
        val actual = listOf(
            "203.0.113.7", "::ffff:203.0.113.7", "::ffff:cb00:7107", "2001:db8:1:2:3:4:5:6", "2001:db8:1:2::1", "2001:db8:1:3::1", "::1", "localhost", "",
        ).map(::clientNetwork)

        // Check
        val expected = listOf(
            "203.0.113.7", "203.0.113.7", "203.0.113.7", "20010db800010002/64", "20010db800010002/64", "20010db800010003/64",
            "0000000000000000/64", "localhost", "",
        )
        assertEquals(expected, actual)
    }
}
