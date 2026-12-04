package app.moneta.feature.backup

import app.moneta.feature.backup.platform.DesktopBackupPlatform
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.FileColorSourcePreference
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ColorSourcePreferenceTest {
    private val tmp = createTempDirectory("color-source-preference-test").toFile()
    private val work = File(tmp, "work")
    private val dispatcher = StandardTestDispatcher()
    private val platform = DesktopBackupPlatform(work, dispatcher)

    @AfterTest
    fun tearDown() {
        tmp.deleteRecursively()
    }

    @Test
    fun `WHEN nothing stored EXPECT wallpaper source`() = runTest(dispatcher) {
        // Prepare
        val preference = FileColorSourcePreference(platform)
        val expected = ColorSource.Wallpaper

        // Do
        val actual = preference.observe().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing stored EXPECT reading creates no directory`() = runTest(dispatcher) {
        // Prepare
        val preference = FileColorSourcePreference(platform)
        val expected = false

        // Do
        preference.observe().first()
        val actual = work.exists()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source set EXPECT new instance reads it from file`() = runTest(dispatcher) {
        // Prepare
        FileColorSourcePreference(platform).set(ColorSource.Moneta)
        val expected = ColorSource.Moneta

        // Do
        val actual = FileColorSourcePreference(platform).observe().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN file holds unknown text EXPECT wallpaper source`() = runTest(dispatcher) {
        // Prepare
        work.mkdirs()
        File(work, FileColorSourcePreference.COLOR_SOURCE_FILE).writeText("Blue")
        val expected = ColorSource.Wallpaper

        // Do
        val actual = FileColorSourcePreference(platform).observe().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source set while subscribed EXPECT subscriber receives new source`() = runTest(dispatcher) {
        // Prepare
        val preference = FileColorSourcePreference(platform)
        val received = mutableListOf<ColorSource>()
        backgroundScope.launch { preference.observe().collect { received += it } }
        runCurrent()
        val expected = listOf(ColorSource.Wallpaper, ColorSource.Moneta)

        // Do
        preference.set(ColorSource.Moneta)
        runCurrent()
        val actual = received

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source set EXPECT file already written when subscriber receives it`() = runTest(dispatcher) {
        // Prepare
        val preference = FileColorSourcePreference(platform)
        val storedOnEmission = mutableListOf<ColorSource>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            preference.observe().collect { storedOnEmission += FileColorSourcePreference.readStored(platform) }
        }
        runCurrent()
        val expected = listOf(ColorSource.Wallpaper, ColorSource.Moneta)

        // Do
        preference.set(ColorSource.Moneta)
        runCurrent()
        val actual = storedOnEmission

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing stored EXPECT readStored gives wallpaper source`() {
        // Prepare
        val expected = ColorSource.Wallpaper

        // Do
        val actual = FileColorSourcePreference.readStored(platform)

        // Check
        assertEquals(expected, actual)
    }
}
