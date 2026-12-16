package app.moneta.sync.client

import app.moneta.core.database.DesktopDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.SyncServerAddress
import app.moneta.core.model.common.UpdateServerAddress
import app.moneta.core.rates.di.ratesModule
import app.moneta.sync.client.di.syncModule
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.runBlocking
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

/** The family server is only the saved one: our own (update) address never stands in for it. */
class SyncServerAddressTest {
    private val server = TestServer()
    private val dir: File = Files.createTempDirectory("moneta-address").toFile()
    private val koinApp = koinApplication {
        modules(
            databaseModule(DesktopDatabasePlatform(File(dir, "moneta.db"))),
            ratesModule,
            syncModule,
            module {
                single<Clock> { Clock.System }
                single<UpdateServerAddress> { UpdateServerAddress { OUR_SERVER } }
            },
        )
    }
    private val koin: Koin = koinApp.koin
    private val engine: SyncEngine = koin.get()
    private val address: SyncServerAddress = koin.get()

    @AfterTest
    fun tearDown() {
        koinApp.close()
        dir.deleteRecursively()
        server.close()
    }

    @Test
    fun `WHEN the device is not in a family but our server is built in EXPECT no family server address`() = runBlocking {
        // Prepare
        val expected: String? = null

        // Do
        val actual = address.current()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a family is created EXPECT the entered address saved and sync going to it`() = runBlocking {
        // Prepare
        val expected = listOf<Any?>(server.url, server.url, true)

        // Do
        engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val actual = listOf(engine.serverUrl(), address.current(), engine.syncOnce().ok)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a family is joined EXPECT the entered address saved and sync going to it`() = runBlocking {
        // Prepare
        val expected = listOf<Any?>(server.url, server.url, true)
        val owner = TestClient("owner", System.currentTimeMillis())
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val code = owner.engine.createInvite().code

        // Do
        engine.join(server.url, code, "Member", "Tablet")
        val actual = listOf(engine.serverUrl(), address.current(), engine.syncOnce().ok)
        owner.close()

        // Check
        assertEquals(expected, actual)
    }

    private companion object {
        const val OUR_SERVER = "https://sync.our.example.invalid"
    }
}
