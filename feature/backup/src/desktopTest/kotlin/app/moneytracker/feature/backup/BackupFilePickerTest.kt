package app.moneytracker.feature.backup

import app.moneytracker.feature.backup.ui.picker.exportFile
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class BackupFilePickerTest {
    private val dir = createTempDirectory("picker-test").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `WHEN name has extension in other case EXPECT chosen file unchanged`() {
        // Prepare
        val chosen = File(dir, "copy.SQLITE")
        val expected = chosen

        // Do
        val actual = exportFile(chosen)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name has no extension EXPECT extension appended`() {
        // Prepare
        val expected = File(dir, "copy.sqlite")

        // Do
        val actual = exportFile(File(dir, "copy"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name with appended extension exists EXPECT free name with counter`() {
        // Prepare
        File(dir, "copy.sqlite").writeText("taken")
        val expected = File(dir, "copy-2.sqlite")

        // Do
        val actual = exportFile(File(dir, "copy"))

        // Check
        assertEquals(expected, actual)
    }
}
