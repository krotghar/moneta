import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.moneta.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    // The Keychain refuses a process without entitlements; on the simulator they are a section of the binary.
    iosSimulatorArm64().binaries.getTest(NativeBuildType.DEBUG).linkerOpts(
        "-sectcreate", "__TEXT", "__entitlements", file("src/iosTest/keychain.entitlements").path,
    )

    sourceSets {
        commonMain.dependencies {
            api(projects.core.database)
            api(projects.sync.protocol)
            implementation(projects.core.rates)
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.encoding)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.work.runtime)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
            implementation(projects.core.budget)
            implementation(projects.core.analytics)
            implementation(projects.server)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.netty)
            implementation(libs.zonky.embedded.postgres)
            implementation(project.dependencies.platform(libs.zonky.postgres.binaries.bom))
            runtimeOnly(libs.zonky.postgres.binaries.darwin.arm64v8)
            runtimeOnly(libs.zonky.postgres.binaries.darwin.amd64)
            runtimeOnly(libs.zonky.postgres.binaries.linux.amd64)
        }
    }
}

// The Keychain answers only on a booted simulator, see `moneta.ios.simulator` in the convention plugin.
if (!providers.gradleProperty("moneta.ios.simulator").isPresent) {
    tasks.withType<KotlinNativeSimulatorTest>().configureEach { filter.excludeTestsMatching("*.KeychainSyncTokenStoreTest") }
}

val liveServer = listOf("moneta.live.url", "moneta.live.secret").mapNotNull { key -> providers.gradleProperty(key).orNull?.let { key to it } }
tasks.withType<Test>().configureEach { liveServer.forEach { (key, value) -> systemProperty(key, value) } }
tasks.withType<KotlinNativeSimulatorTest>().configureEach { liveServer.forEach { (key, value) -> environment("SIMCTL_CHILD_$key", value) } }
