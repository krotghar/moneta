package app.moneta.server

import io.ktor.server.testing.testApplication
import kotlin.test.Test

class TwoDevicesOfflineScenarioTest {

    @Test
    fun `WHEN two devices edit offline and sync in inconvenient order EXPECT the S4 result on both`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        fixture.clock.millis = System.currentTimeMillis()
        application { module(fixture.deps) }
        val scenario = TwoDevicesScenario(jsonClient(), fixture.bootstrapSecret)

        // Do + Check
        scenario.run()
    }
}
