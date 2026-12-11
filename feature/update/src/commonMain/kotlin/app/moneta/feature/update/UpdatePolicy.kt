package app.moneta.feature.update

object UpdatePolicy {
    private const val CHECK_INTERVAL_MILLIS = 10L * 60 * 1000
    private const val NUDGE_INTERVAL_MILLIS = 24L * 60 * 60 * 1000

    /**
     * A check is due when there was none, 10 minutes have passed, or the clock was set back: the app checks on every
     * open, and switching between apps does not hit the server more often.
     */
    fun isCheckDue(now: Long, lastCheckAt: Long?): Boolean =
        lastCheckAt == null || now < lastCheckAt || now - lastCheckAt >= CHECK_INTERVAL_MILLIS

    /** Only `versionCode` is compared; `versionName` is for display. */
    fun isNewer(info: UpdateInfo, currentVersionCode: Int): Boolean = info.versionCode > currentVersionCode

    /** The installed version is below the minimum of [info], a newer version the user can install. */
    fun isRequired(info: UpdateInfo?, currentVersionCode: Int): Boolean {
        val min = info?.minVersionCode ?: return false
        return isNewer(info, currentVersionCode) && min > currentVersionCode
    }

    /** The reminder snackbar shows at most once a day per version. */
    fun isNudgeDue(now: Long, versionCode: Int, last: UpdateNudge?): Boolean =
        last == null || last.versionCode != versionCode || now < last.at || now - last.at >= NUDGE_INTERVAL_MILLIS
}
