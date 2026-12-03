package app.moneta.feature.update

import kotlin.test.Test
import kotlin.test.assertEquals

private const val EMPTY_HASH = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
private const val ABC_HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
private val abc = "abc".encodeToByteArray()

class Sha256HasherTest {

    @Test
    fun `WHEN nothing hashed EXPECT empty input vector`() {
        // Prepare
        val hasher = Sha256Hasher()

        // Do
        val actual = hasher.digestHex()

        // Check
        assertEquals(EMPTY_HASH, actual)
    }

    @Test
    fun `WHEN abc hashed EXPECT known vector`() {
        // Prepare
        val hasher = Sha256Hasher()

        // Do
        hasher.update(abc, 0, abc.size)
        val actual = hasher.digestHex()

        // Check
        assertEquals(ABC_HASH, actual)
    }

    @Test
    fun `WHEN abc fed in chunks EXPECT same hash`() {
        // Prepare
        val hasher = Sha256Hasher()

        // Do
        hasher.update(abc, 0, 1)
        hasher.update(abc, 1, 2)
        val actual = hasher.digestHex()

        // Check
        assertEquals(ABC_HASH, actual)
    }
}
