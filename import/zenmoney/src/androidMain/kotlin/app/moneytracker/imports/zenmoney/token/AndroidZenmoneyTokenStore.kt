package app.moneytracker.imports.zenmoney.token

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The token is encrypted with AES-256-GCM using a non-exportable Android Keystore key. The ciphertext
 * (IV + data) lives in `noBackupFilesDir`, so it is excluded from automatic backups.
 * An unreadable file (lost key, corrupted data) is deleted and reported as "no token".
 */
class AndroidZenmoneyTokenStore(context: Context) : ZenmoneyTokenStore {

    private val file = File(context.noBackupFilesDir, FILE_NAME)

    override suspend fun read(): ZenmoneyToken? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        try {
            val bytes = file.readBytes()
            if (bytes.size <= IV_SIZE_BYTES) error("Token file is too short")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(TAG_SIZE_BITS, bytes, 0, IV_SIZE_BYTES),
            )
            val plain = cipher.doFinal(bytes, IV_SIZE_BYTES, bytes.size - IV_SIZE_BYTES)
            ZenmoneyToken(String(plain, Charsets.UTF_8))
        } catch (error: GeneralSecurityException) {
            discardUnreadable()
        } catch (error: IOException) {
            discardUnreadable()
        } catch (error: IllegalStateException) {
            discardUnreadable()
        }
    }

    override suspend fun save(token: ZenmoneyToken) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.value.toByteArray(Charsets.UTF_8))
        file.writeBytes(cipher.iv + encrypted)
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
        Unit
    }

    /** Drops the file and the Keystore entry so that the next save starts from a fresh key. */
    private fun discardUnreadable(): ZenmoneyToken? {
        file.delete()
        try {
            KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        } catch (error: GeneralSecurityException) {
            // Nothing else to do: the next save generates a key if the entry is gone.
        } catch (error: IOException) {
            // Same as above.
        }
        return null
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val FILE_NAME = "zenmoney.token"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "money_tracker_zenmoney_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE_BYTES = 12
        const val TAG_SIZE_BITS = 128
    }
}
