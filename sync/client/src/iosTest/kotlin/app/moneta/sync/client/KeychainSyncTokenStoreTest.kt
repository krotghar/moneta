package app.moneta.sync.client

import kotlinx.coroutines.test.runTest
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals

class KeychainSyncTokenStoreTest {
    private val service = "app.moneta.sync.test.${NSUUID().UUIDString}"
    private val store = KeychainSyncTokenStore(service)

    @Test
    fun `WHEN nothing saved EXPECT no token`() = runTest {
        // Prepare
        val expected: String? = null

        // Do
        val actual = store.read()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token saved EXPECT another store of the service reads it`() = runTest {
        // Prepare
        val expected = "токен-1"

        // Do
        store.save(expected)
        val actual = KeychainSyncTokenStore(service).read()
        store.clear()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token saved over an old one EXPECT the new one`() = runTest {
        // Prepare
        val expected = "second"
        store.save("first")

        // Do
        store.save(expected)
        val actual = store.read()
        store.clear()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN token cleared twice EXPECT no token`() = runTest {
        // Prepare
        val expected: String? = null
        store.save("first")

        // Do
        store.clear()
        store.clear()
        val actual = store.read()

        // Check
        assertEquals(expected, actual)
    }
}
