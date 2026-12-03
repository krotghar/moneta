package app.moneta.feature.update

object UpdatePolicy {
    private const val CHECK_INTERVAL_MILLIS = 24L * 60 * 60 * 1000

    /** A check is due when there was none, a day has passed, or the clock was set back. */
    fun isCheckDue(now: Long, lastCheckAt: Long?): Boolean =
        lastCheckAt == null || now < lastCheckAt || now - lastCheckAt >= CHECK_INTERVAL_MILLIS

    /** Only `versionCode` is compared; `versionName` is for display. */
    fun isNewer(info: UpdateInfo, currentVersionCode: Int): Boolean = info.versionCode > currentVersionCode

    /** The reminder snackbar shows at most once a day per version. */
    fun isNudgeDue(now: Long, versionCode: Int, last: UpdateNudge?): Boolean =
        last == null || last.versionCode != versionCode || now < last.at || now - last.at >= CHECK_INTERVAL_MILLIS
}
