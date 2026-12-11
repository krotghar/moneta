package app.moneta.feature.update

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class UpdateManifestException(message: String, cause: Throwable? = null) : Exception(message, cause)

fun updateManifestUrl(serverUrl: String): String = serverUrl.trim().trimEnd('/') + "/updates/android.json"

object UpdateManifest {
    private val json = Json { ignoreUnknownKeys = true }
    private val sha256Pattern = Regex("[0-9a-fA-F]{64}")

    @Serializable
    private class Raw(
        val versionCode: Int? = null,
        val versionName: String? = null,
        val apk: String? = null,
        val sha256: String? = null,
        val changes: List<String> = emptyList(),
        val size: Long? = null,
        val date: String? = null,
        val minVersionCode: Int? = null,
    )

    /** Parses `android.json`; a relative `apk` is resolved against the directory of [manifestUrl]. */
    fun parse(json: String, manifestUrl: String): UpdateInfo {
        val raw = try {
            this.json.decodeFromString<Raw>(json)
        } catch (e: SerializationException) {
            throw UpdateManifestException("Manifest is not valid JSON", e)
        } catch (e: IllegalArgumentException) {
            throw UpdateManifestException("Manifest is not valid JSON", e)
        }
        val versionCode = raw.versionCode?.takeIf { it > 0 } ?: throw UpdateManifestException("versionCode is missing or not positive")
        val versionName = raw.versionName?.takeIf { it.isNotBlank() } ?: throw UpdateManifestException("versionName is empty")
        val sha256 = raw.sha256?.trim()?.takeIf { sha256Pattern.matches(it) } ?: throw UpdateManifestException("sha256 is not 64 hex characters")
        val apk = raw.apk?.trim()?.takeIf { it.isNotEmpty() } ?: throw UpdateManifestException("apk is empty")
        val apkUrl = if (apk.startsWith("http://") || apk.startsWith("https://")) {
            apk
        } else {
            manifestUrl.substringBeforeLast('/') + "/" + apk.trimStart('/')
        }
        val publishedOn = raw.date?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
        // A minimum above the published version could not be met by updating: it is ignored.
        val minVersionCode = raw.minVersionCode?.takeIf { it in 1..versionCode }
        return UpdateInfo(versionCode, versionName, apkUrl, sha256.lowercase(), raw.changes, raw.size?.takeIf { it > 0 }, publishedOn, minVersionCode)
    }
}
