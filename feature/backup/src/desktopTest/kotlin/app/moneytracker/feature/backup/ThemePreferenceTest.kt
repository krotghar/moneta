package app.moneytracker.feature.backup

import app.moneytracker.feature.backup.platform.BackupPlatform
import app.moneytracker.feature.backup.platform.DesktopBackupPlatform
import app.moneytracker.feature.backup.settings.FileThemePreference
import app.moneytracker.feature.backup.settings.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ThemePreferenceTest {
    private val tmp = createTempDirectory("theme-preference-test").toFile()
    private val work = File(tmp, "work")
    private val dispatcher = StandardTestDispatcher()
    private val platform = DesktopBackupPlatform(work, dispatcher)

    @AfterTest
    fun tearDown() {
        tmp.deleteRecursively()
    }

    @Test
    fun `WHEN nothing stored EXPECT system mode`() = runTest(dispatcher) {
        // Prepare
        val preference = FileThemePreference(platform)
        val expected = ThemeMode.System

        // Do
        val actual = preference.observe().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing stored EXPECT reading creates no directory`() = runTest(dispatcher) {
        // Prepare
        val preference = FileThemePreference(platform)
        val expected = false

        // Do
        preference.observe().first()
        val actual = work.exists()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mode set while subscribed EXPECT subscriber receives new mode`() = runTest(dispatcher) {
        // Prepare
        val preference = FileThemePreference(platform)
        val received = mutableListOf<ThemeMode>()
        backgroundScope.launch { preference.observe().collect { received += it } }
        runCurrent()
        val expected = listOf(ThemeMode.System, ThemeMode.Dark)

        // Do
        preference.set(ThemeMode.Dark)
        runCurrent()
        val actual = received

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mode cannot be saved EXPECT subscriber still receives new mode`() = runTest(dispatcher) {
        // Prepare
        val unwritable = object : BackupPlatform by platform {
            override fun writeText(path: String, text: String) = throw IOException("synthetic failure")
        }
        val preference = FileThemePreference(unwritable)
        val received = mutableListOf<ThemeMode>()
        backgroundScope.launch { preference.observe().collect { received += it } }
        runCurrent()
        val expected = listOf(ThemeMode.System, ThemeMode.Light)

        // Do
        preference.set(ThemeMode.Light)
        runCurrent()
        val actual = received

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mode read once EXPECT cached mode available at once`() = runTest(dispatcher) {
        // Prepare
        FileThemePreference(platform).set(ThemeMode.Dark)
        val preference = FileThemePreference(platform)
        preference.observe().first()
        val expected: ThemeMode? = ThemeMode.Dark

        // Do
        val actual = preference.cached()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mode set EXPECT new instance reads it from file`() = runTest(dispatcher) {
        // Prepare
        FileThemePreference(platform).set(ThemeMode.Light)
        val expected = ThemeMode.Light

        // Do
        val actual = FileThemePreference(platform).observe().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN file holds unknown text EXPECT system mode`() = runTest(dispatcher) {
        // Prepare
        work.mkdirs()
        File(work, "theme").writeText("sepia")
        val expected = ThemeMode.System

        // Do
        val actual = FileThemePreference(platform).observe().first()

        // Check
        assertEquals(expected, actual)
    }
}
