package app.moneta.feature.update

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/** A published app version as the update manifest describes it. */
@Serializable
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changes: List<String>,
    val sizeBytes: Long? = null,
    val publishedOn: LocalDate? = null,
    /** Versions below this one may not be used any more; `null` — no minimum. */
    val minVersionCode: Int? = null,
)
