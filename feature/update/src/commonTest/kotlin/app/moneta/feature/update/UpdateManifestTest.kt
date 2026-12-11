package app.moneta.feature.update

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val MANIFEST_URL = "https://h.example.invalid/updates/android.json"
private const val HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
private const val FULL_JSON =
    """{"versionCode": 12, "versionName": "0.2.1", "apk": "moneta-0.2.1.apk", "sha256": "$HASH", "changes": ["One", "Two"]}"""

class UpdateManifestTest {

    @Test
    fun `WHEN full manifest parsed EXPECT whole UpdateInfo`() {
        // Prepare
        val expected = UpdateInfo(12, "0.2.1", "https://h.example.invalid/updates/moneta-0.2.1.apk", HASH, listOf("One", "Two"))

        // Do
        val actual = UpdateManifest.parse(FULL_JSON, MANIFEST_URL)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN apk is absolute EXPECT it kept as is`() {
        // Prepare
        val json = FULL_JSON.replace("moneta-0.2.1.apk", "https://cdn.example.invalid/a.apk")
        val expected = "https://cdn.example.invalid/a.apk"

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL).apkUrl

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN changes missing EXPECT empty list`() {
        // Prepare
        val json = """{"versionCode": 12, "versionName": "0.2.1", "apk": "a.apk", "sha256": "$HASH"}"""
        val expected = emptyList<String>()

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL).changes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manifest has extra fields such as size EXPECT parsed`() {
        // Prepare
        val json = FULL_JSON.replace("\"changes\"", "\"size\": 123456, \"extra\": {\"a\": 1}, \"changes\"")
        val expected = UpdateManifest.parse(FULL_JSON, MANIFEST_URL).copy(sizeBytes = 123_456L)

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sha256 is upper case EXPECT lower case`() {
        // Prepare
        val json = FULL_JSON.replace(HASH, HASH.uppercase())
        val expected = HASH

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL).sha256

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN versionCode missing EXPECT UpdateManifestException`() {
        // Prepare
        val json = FULL_JSON.replace("\"versionCode\": 12,", "")

        // Do / Check
        assertFailsWith<UpdateManifestException> { UpdateManifest.parse(json, MANIFEST_URL) }
    }

    @Test
    fun `WHEN versionCode not positive EXPECT UpdateManifestException`() {
        // Prepare
        val json = FULL_JSON.replace("12", "0")

        // Do / Check
        assertFailsWith<UpdateManifestException> { UpdateManifest.parse(json, MANIFEST_URL) }
    }

    @Test
    fun `WHEN sha256 is not 64 hex EXPECT UpdateManifestException`() {
        // Prepare
        val json = FULL_JSON.replace(HASH, "abc")

        // Do / Check
        assertFailsWith<UpdateManifestException> { UpdateManifest.parse(json, MANIFEST_URL) }
    }

    @Test
    fun `WHEN apk is empty EXPECT UpdateManifestException`() {
        // Prepare
        val json = FULL_JSON.replace("moneta-0.2.1.apk", "")

        // Do / Check
        assertFailsWith<UpdateManifestException> { UpdateManifest.parse(json, MANIFEST_URL) }
    }

    @Test
    fun `WHEN text is not JSON EXPECT UpdateManifestException`() {
        // Prepare / Do / Check
        assertFailsWith<UpdateManifestException> { UpdateManifest.parse("<html>", MANIFEST_URL) }
    }

    @Test
    fun `WHEN server url has trailing slash or not EXPECT same manifest url`() {
        // Prepare
        val expected = updateManifestUrl("https://h.example.invalid")

        // Do
        val actual = updateManifestUrl(" https://h.example.invalid/ ")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manifest has size and date EXPECT them in UpdateInfo`() {
        // Prepare
        val json = FULL_JSON.replace("\"changes\"", "\"size\": 19293798, \"date\": \"2026-12-03\", \"changes\"")
        val expected = UpdateInfo(
            12, "0.2.1", "https://h.example.invalid/updates/moneta-0.2.1.apk", HASH, listOf("One", "Two"),
            19_293_798L, LocalDate(2026, 12, 3),
        )

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN size is not positive and date is broken EXPECT manifest accepted without them`() {
        // Prepare
        val json = FULL_JSON.replace("\"changes\"", "\"size\": 0, \"date\": \"3 декабря\", \"changes\"")
        val expected = listOf<Any?>(null, null)

        // Do
        val info = UpdateManifest.parse(json, MANIFEST_URL)
        val actual = listOf(info.sizeBytes, info.publishedOn)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minVersionCode present EXPECT it in UpdateInfo`() {
        // Prepare
        val json = FULL_JSON.replace("\"versionCode\": 12,", "\"versionCode\": 12, \"minVersionCode\": 10,")
        val expected = 10

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL).minVersionCode

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minVersionCode above versionCode EXPECT no minimum`() {
        // Prepare
        val json = FULL_JSON.replace("\"versionCode\": 12,", "\"versionCode\": 12, \"minVersionCode\": 13,")
        val expected: Int? = null

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL).minVersionCode

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minVersionCode is zero EXPECT no minimum`() {
        // Prepare
        val json = FULL_JSON.replace("\"versionCode\": 12,", "\"versionCode\": 12, \"minVersionCode\": 0,")
        val expected: Int? = null

        // Do
        val actual = UpdateManifest.parse(json, MANIFEST_URL).minVersionCode

        // Check
        assertEquals(expected, actual)
    }
}
