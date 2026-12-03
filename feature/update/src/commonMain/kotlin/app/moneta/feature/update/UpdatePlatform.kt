package app.moneta.feature.update

/** Where the downloaded APK is written. */
interface UpdateSink {
    fun write(bytes: ByteArray, offset: Int, length: Int)

    fun close()
}

/** A downloaded APK read back in chunks, to check its hash again. */
interface UpdateSource {
    /** Number of bytes read, or -1 at the end. */
    fun read(buffer: ByteArray): Int

    fun close()
}

interface UpdatePlatform {
    /** In-app updating exists only on Android. */
    val supported: Boolean

    fun currentVersionCode(): Int?

    fun currentVersionName(): String?

    /** Path of the file to download [versionCode] into; older downloads are removed. */
    fun apkFile(versionCode: Int): String

    /** Path of the already downloaded file of [versionCode], if it is there. */
    fun downloadedApk(versionCode: Int): String?

    fun canInstall(): Boolean

    fun openInstallPermissionSettings()

    fun install(path: String)

    fun openSink(path: String): UpdateSink

    fun openSource(path: String): UpdateSource

    fun delete(path: String)
}
