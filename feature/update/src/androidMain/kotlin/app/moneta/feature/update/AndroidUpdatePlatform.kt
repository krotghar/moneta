package app.moneta.feature.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

internal class AndroidUpdatePlatform(private val context: Context) : UpdatePlatform {
    override val supported: Boolean = true

    // One PackageManager call: the version does not change while the process lives, and the row asks for it on every redraw.
    private val installed by lazy { packageInfo() }

    override fun currentVersionCode(): Int? = installed?.let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode.toInt() else @Suppress("DEPRECATION") it.versionCode
    }

    override fun currentVersionName(): String? = installed?.versionName

    override fun apkFile(versionCode: Int): String {
        val dir = File(context.cacheDir, "updates")
        dir.deleteRecursively()
        dir.mkdirs()
        return File(dir, "moneta-$versionCode.apk").path
    }

    override fun downloadedApk(versionCode: Int): String? =
        File(File(context.cacheDir, "updates"), "moneta-$versionCode.apk").takeIf { it.isFile && it.length() > 0 }?.path

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    override fun install(path: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", File(path))
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    override fun openSink(path: String): UpdateSink {
        val file = File(path)
        file.parentFile?.mkdirs()
        val stream = FileOutputStream(file)
        return object : UpdateSink {
            override fun write(bytes: ByteArray, offset: Int, length: Int) = stream.write(bytes, offset, length)

            override fun close() = stream.close()
        }
    }

    override fun openSource(path: String): UpdateSource {
        val stream = FileInputStream(File(path))
        return object : UpdateSource {
            override fun read(buffer: ByteArray): Int = stream.read(buffer)

            override fun close() = stream.close()
        }
    }

    override fun delete(path: String) {
        File(path).delete()
    }

    private fun packageInfo() = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
}
