package app.moneta.server

import app.moneta.server.auth.TokenGenerator
import app.moneta.server.auth.TokenHasher
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TokenHasherTest {

    @Test
    fun `WHEN hashing the same secret twice EXPECT equal hashes`() {
        // Prepare
        val expected = TokenHasher.hash("secret").toList()

        // Do
        val actual = TokenHasher.hash("secret").toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN hashing different secrets EXPECT different hashes`() {
        // Prepare
        val first = TokenHasher.hash("secret-one").toList()

        // Do
        val actual = TokenHasher.hash("secret-two").toList()

        // Check
        assertTrue(first != actual)
    }

    @Test
    fun `WHEN hashing EXPECT SHA-256 length`() {
        // Prepare
        val expected = 32

        // Do
        val actual = TokenHasher.hash("secret").size

        // Check
        assertEquals(expected, actual)
    }
}

class InviteCodeTest {
    private val generator = TokenGenerator(Random(7))

    @Test
    fun `WHEN generating a device token EXPECT prefix and 32 bytes of base64url`() {
        // Prepare
        val expected = 3 + 43

        // Do
        val actual = generator.deviceToken().length

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN generating device tokens twice EXPECT different tokens`() {
        // Prepare
        val first = generator.deviceToken()

        // Do
        val actual = generator.deviceToken()

        // Check
        assertTrue(first != actual)
    }

    @Test
    fun `WHEN generating an invite code EXPECT XXXX-XXXX from the unambiguous alphabet`() {
        // Prepare
        val expected = true

        // Do
        val code = generator.inviteCode()
        val actual = code.length == 9 && code[4] == '-' && code.filter { it != '-' }.all { it in TokenGenerator.ALPHABET }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN alphabet is inspected EXPECT no I L O U`() {
        // Prepare
        val expected = ""

        // Do
        val actual = TokenGenerator.ALPHABET.filter { it in "ILOU" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN normalizing a hand typed code EXPECT upper case without dash and with O as 0 and I L as 1`() {
        // Prepare
        val expected = "01AB1234"

        // Do
        val actual = TokenGenerator.normalizeCode(" oiab-l234 ")

        // Check
        assertEquals(expected, actual)
    }
}
