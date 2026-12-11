package app.moneta.feature.update

import kotlin.test.Test
import kotlin.test.assertEquals

private const val MINUTE = 60_000L
private const val HOUR = 3_600_000L
private const val LAST = 1_000_000_000L
private val info = UpdateInfo(12, "0.2.1", "https://h.example.invalid/a.apk", "00", emptyList())

class UpdatePolicyTest {

    @Test
    fun `WHEN no previous check EXPECT due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isCheckDue(LAST, null)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN exactly 10 minutes passed EXPECT due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isCheckDue(LAST + 10 * MINUTE, LAST)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN 9 minutes 59 seconds passed EXPECT not due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isCheckDue(LAST + 10 * MINUTE - 1_000, LAST)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN clock set back EXPECT due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isCheckDue(LAST - 1, LAST)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN published versionCode is greater EXPECT newer`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNewer(info, 11)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN published versionCode is equal EXPECT not newer`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNewer(info, 12)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN published versionCode is lower EXPECT not newer`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNewer(info, 13)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN no reminder was shown EXPECT nudge due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNudgeDue(LAST, 12, null)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN reminder was for another version EXPECT nudge due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNudgeDue(LAST + HOUR, 12, UpdateNudge(11, LAST))

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN same version reminded 24 hours ago EXPECT nudge due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNudgeDue(LAST + 24 * HOUR, 12, UpdateNudge(12, LAST))

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN same version reminded less than a day ago EXPECT nudge not due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNudgeDue(LAST + 24 * HOUR - 60_000, 12, UpdateNudge(12, LAST))

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN clock set back after reminder EXPECT nudge due`() {
        // Prepare / Do
        val actual = UpdatePolicy.isNudgeDue(LAST - 1, 12, UpdateNudge(12, LAST))

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN minimum is above installed version EXPECT required`() {
        // Prepare / Do
        val actual = UpdatePolicy.isRequired(info.copy(minVersionCode = 12), 11)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN minimum equals installed version EXPECT not required`() {
        // Prepare / Do
        val actual = UpdatePolicy.isRequired(info.copy(minVersionCode = 11), 11)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN version has no minimum EXPECT not required`() {
        // Prepare / Do
        val actual = UpdatePolicy.isRequired(info, 11)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN no version is known EXPECT not required`() {
        // Prepare / Do
        val actual = UpdatePolicy.isRequired(null, 11)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN required version is already installed EXPECT not required`() {
        // Prepare / Do
        val actual = UpdatePolicy.isRequired(info.copy(minVersionCode = 12), 12)

        // Check
        assertEquals(false, actual)
    }
}
