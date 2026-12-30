import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

class KmpLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply(libs.pluginId("kotlin-multiplatform"))
        pluginManager.apply(libs.pluginId("android-kotlin-multiplatform-library"))

        extensions.configure<KotlinMultiplatformExtension> {
            (this as ExtensionAware).extensions.configure<KotlinMultiplatformAndroidLibraryTarget>("android") {
                namespace = moduleNamespace()
                compileSdk = libs.versionInt("android-compileSdk")
                minSdk = libs.versionInt("android-minSdk")
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                }
            }

            jvm("desktop") {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                }
            }

            if (path !in notForWeb) {
                @OptIn(ExperimentalWasmDsl::class)
                wasmJs {
                    browser()
                }
            }

            if (path in forIos) {
                // The SQLDelight plugin links SQLite only where it is applied, the tests of the other modules open a database too.
                listOf(iosArm64(), iosSimulatorArm64()).forEach { it.binaries.all { linkerOpts("-lsqlite3") } }
            }

            sourceSets.getByName("commonTest").dependencies {
                implementation(libs.library("kotlin-test"))
            }
        }

        if (path in forIos) configureSimulator()

        // Browser tests run in a headless browser through karma: only the database driver needs them.
        if (path != ":core:database") {
            tasks.matching { it.name.contains("WasmJs") && it.name.contains("Test") || it.name == "wasmJsBrowserTest" }
                .configureEach { enabled = false }
        }
    }
}

/**
 * `-Pmoneta.ios.simulator=<udid>` runs the tests on that simulator, which must be booted: the Keychain answers only there.
 * Without it they run standalone on a simulator that Kotlin picks, with nothing booted and no window.
 */
private fun Project.configureSimulator() {
    val simulator = providers.gradleProperty("moneta.ios.simulator").orNull ?: return
    tasks.withType<KotlinNativeSimulatorTest>().configureEach {
        device.set(simulator)
        standalone.set(false)
    }
}

/** The shared code of the iOS app, and the sections whose Compose screens it shows. */
private val forIos = setOf(
    ":core:model", ":core:budget", ":core:database", ":core:rates", ":core:analytics", ":sync:protocol", ":sync:client",
    ":core:navigation", ":core:designsystem",
    ":feature:operations", ":feature:accounts", ":feature:debts", ":feature:categories", ":feature:currency", ":feature:budget",
    ":feature:analytics", ":feature:sync", ":feature:backup", ":feature:reminders", ":feature:widgets",
)

/** Not built for the browser: Zen-money import is out of web v1, widgets are for phones. */
private val notForWeb = setOf(":import:zenmoney", ":feature:import", ":feature:widgets")
