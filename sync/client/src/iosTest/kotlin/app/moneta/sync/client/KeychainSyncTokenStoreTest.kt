package app.moneta.sync.client

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ptr
import kotlinx.coroutines.test.runTest
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSUUID
import platform.Security.SecItemCopyMatching
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.darwin.OSStatus
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalForeignApi::class)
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

    /** What of the item matches the asked accessibility: the background reads the token on a locked phone. */
    @Test
    fun `WHEN token saved and saved again EXPECT it readable after the first unlock and only on this phone`() = runTest {
        // Prepare
        val expected = listOf(errSecSuccess, errSecSuccess)

        // Do
        store.save("first")
        val added = statusOfAccessibleAfterFirstUnlock()
        store.save("second")
        val actual = listOf(added, statusOfAccessibleAfterFirstUnlock())
        store.clear()

        // Check
        assertEquals(expected, actual)
    }

    private fun statusOfAccessibleAfterFirstUnlock(): OSStatus {
        val query = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        val name = CFBridgingRetain(service)
        CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
        CFDictionaryAddValue(query, kSecAttrService, name)
        CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
        val status = SecItemCopyMatching(query, null)
        CFRelease(name)
        CFRelease(query)
        return status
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
