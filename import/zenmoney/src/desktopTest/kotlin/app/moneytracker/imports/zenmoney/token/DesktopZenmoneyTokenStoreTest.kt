package app.moneytracker.imports.zenmoney.token

import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val syntheticToken = ZenmoneyToken("synthetic")

class DesktopZenmoneyTokenStoreTest {

    @Test
    fun `WHEN token saved EXPECT same token read back`() = runTest {
        // Prepare
        val dir = Files.createTempDirectory("zm-token-test")
        val store = DesktopZenmoneyTokenStore(dir.resolve("nested").resolve("zenmoney.token"))

        // Do
        store.save(syntheticToken)

        // Check
        val expected = syntheticToken
        val actual = store.read()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing saved EXPECT null`() = runTest {
        // Prepare
        val dir = Files.createTempDirectory("zm-token-test")
        val store = DesktopZenmoneyTokenStore(dir.resolve("zenmoney.token"))

        // Do
        val actual = store.read()

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN token cleared EXPECT null`() = runTest {
        // Prepare
        val dir = Files.createTempDirectory("zm-token-test")
        val store = DesktopZenmoneyTokenStore(dir.resolve("zenmoney.token"))
        store.save(syntheticToken)

        // Do
        store.clear()

        // Check
        val actual = store.read()
        assertNull(actual)
    }

    @Test
    fun `WHEN token saved twice EXPECT last one read`() = runTest {
        // Prepare
        val dir = Files.createTempDirectory("zm-token-test")
        val store = DesktopZenmoneyTokenStore(dir.resolve("zenmoney.token"))
        store.save(syntheticToken)

        // Do
        store.save(ZenmoneyToken("synthetic-second"))

        // Check
        val expected = ZenmoneyToken("synthetic-second")
        val actual = store.read()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token saved on posix file system EXPECT owner-only permissions`() = runTest {
        // Prepare
        val dir = Files.createTempDirectory("zm-token-test")
        val file = dir.resolve("zenmoney.token")
        val store = DesktopZenmoneyTokenStore(file)
        val isPosix = file.fileSystem.supportedFileAttributeViews().contains("posix")

        // Do
        store.save(syntheticToken)

        // Check
        if (isPosix) {
            val expected = "rw-------"
            val actual = PosixFilePermissions.toString(Files.getPosixFilePermissions(file))
            assertEquals(expected, actual)
        } else {
            assertTrue(Files.exists(file))
        }
    }
}
