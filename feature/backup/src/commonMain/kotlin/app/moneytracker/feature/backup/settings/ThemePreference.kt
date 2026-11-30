package app.moneytracker.feature.backup.settings

import app.moneytracker.feature.backup.platform.BackupPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext

enum class ThemeMode { System, Light, Dark }

/** The user's theme choice; stored outside the database, so a restored backup does not change it. */
interface ThemePreference {
    /** The stored mode first (read when collected), then every change made through [set]. */
    fun observe(): Flow<ThemeMode>

    /** The mode if it is read or set already, so that the first frame can use it; `null` before that. */
    fun cached(): ThemeMode?

    /** Updates the mode at once; a failure to save it keeps the choice for this run only. */
    suspend fun set(mode: ThemeMode)
}

/** Keeps the choice in a small file of the feature's work directory, like the last export time. */
internal class FileThemePreference(private val platform: BackupPlatform) : ThemePreference {
    private val cache = MutableStateFlow<ThemeMode?>(null)

    override fun observe(): Flow<ThemeMode> = flow {
        if (cache.value == null) {
            val stored = withContext(platform.dispatcher) { read() }
            cache.compareAndSet(null, stored)
        }
        emitAll(cache.filterNotNull())
    }

    override fun cached(): ThemeMode? = cache.value

    override suspend fun set(mode: ThemeMode) {
        cache.value = mode
        try {
            withContext(platform.dispatcher) { platform.writeText(file, mode.name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // The choice stays in the cache for this run; failing to save it must not break the screen.
        }
    }

    private val file get() = "${platform.workDirectoryPath}/theme"

    private fun read(): ThemeMode = try {
        platform.readText(file)?.trim()?.let { text -> ThemeMode.entries.firstOrNull { it.name == text } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        null
    } ?: ThemeMode.System
}
