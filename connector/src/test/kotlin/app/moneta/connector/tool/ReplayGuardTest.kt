package app.moneta.connector.tool

import app.moneta.connector.TestClock
import app.moneta.connector.principal
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

private val OWNER = principal()
private val MEMBER = OWNER.memberId
private val ARGS = JsonObject(emptyMap())

class ReplayGuardTest {
    private val guard = ReplayGuard(TestClock(), max = 2)

    private fun claim(id: String) = guard.claim(OWNER, "tool", id, ARGS)

    @Test
    fun `WHEN the limit is exceeded EXPECT a done call forgotten before an unknown one`() {
        // Prepare
        claim("unknown")
        guard.unknown(MEMBER, "tool", "unknown", createdOnce = false)
        claim("done")
        guard.done(MEMBER, "tool", "done", ARGS)
        val expected = listOf(Claim.Unsafe, Claim.Run(afterUnknown = false))

        // Do
        claim("next")
        val actual = listOf(claim("unknown"), claim("done"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only unknown and running calls are left EXPECT the unknown one forgotten`() {
        // Prepare
        claim("running")
        claim("unknown")
        guard.unknown(MEMBER, "tool", "unknown", createdOnce = false)
        val expected = listOf(Claim.Running, Claim.Run(afterUnknown = false))

        // Do
        claim("next")
        val actual = listOf(claim("running"), claim("unknown"))

        // Check
        assertEquals(expected, actual)
    }
}
