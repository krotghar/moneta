package app.moneta.feature.backup.settings

import app.moneta.feature.backup.platform.BackupPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

enum class ColorSource { Wallpaper, Moneta }

/** The user's choice of where the app and widgets take colours from; stored outside the database, so a restored backup does not change it. */
interface ColorSourcePreference {
    /** The stored source first (read when collected), then every change made through [set]. */
    fun observe(): Flow<ColorSource>

    /** The source if it is read or set already, so that the first frame can use it; `null` before that. */
    fun cached(): ColorSource?

    /** Updates the source at once; a failure to save it keeps the choice for this run only. */
    suspend fun set(source: ColorSource)
}

/** Keeps the choice in a small file of the feature's work directory, like the theme. */
class FileColorSourcePreference(private val platform: BackupPlatform) : ColorSourcePreference {
    private val cache = MutableStateFlow<ColorSource?>(null)

    override fun observe(): Flow<ColorSource> = flow {
        if (cache.value == null) {
            val stored = withContext(platform.dispatcher) { readStored(platform) }
            cache.compareAndSet(null, stored)
        }
        emitAll(cache.filterNotNull())
    }

    override fun cached(): ColorSource? = cache.value

    // The file goes first: widgets are redrawn on the emission and read the file.
    override suspend fun set(source: ColorSource) {
        try {
            withContext(platform.dispatcher) { platform.writeText(file(platform), source.name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // The choice stays in the cache for this run; failing to save it must not break the screen.
        }
        cache.value = source
    }

    companion object {
        const val COLOR_SOURCE_FILE = "colors"

        /** Reads the stored source synchronously; a missing file, garbage or a failure is [ColorSource.Wallpaper]. */
        fun readStored(platform: BackupPlatform): ColorSource = try {
            platform.readText(file(platform))?.trim()?.let { text -> ColorSource.entries.firstOrNull { it.name == text } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } ?: ColorSource.Wallpaper

        private fun file(platform: BackupPlatform) = "${platform.workDirectoryPath}/$COLOR_SOURCE_FILE"
    }
}
