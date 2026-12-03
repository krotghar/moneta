package app.moneta.feature.update

/** Desktop has no in-app updating: nothing but `supported = false` is ever called. */
internal class DesktopUpdatePlatform : UpdatePlatform {
    override val supported: Boolean = false

    override fun currentVersionCode(): Int? = null

    override fun currentVersionName(): String? = null

    override fun apkFile(versionCode: Int): String = unsupported()

    override fun downloadedApk(versionCode: Int): String? = null

    override fun openSource(path: String): UpdateSource = unsupported()

    override fun canInstall(): Boolean = unsupported()

    override fun openInstallPermissionSettings() = unsupported()

    override fun install(path: String) = unsupported()

    override fun openSink(path: String): UpdateSink = unsupported()

    override fun delete(path: String) = unsupported()

    private fun unsupported(): Nothing = error("In-app update is not supported on desktop")
}
