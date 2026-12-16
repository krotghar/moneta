import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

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

            sourceSets.getByName("commonTest").dependencies {
                implementation(libs.library("kotlin-test"))
            }
        }

        // Browser tests run in a headless browser through karma: only the database driver needs them.
        if (path != ":core:database") {
            tasks.matching { it.name.contains("WasmJs") && it.name.contains("Test") || it.name == "wasmJsBrowserTest" }
                .configureEach { enabled = false }
        }
    }
}

/** Not built for the browser: Zen-money import is out of web v1, widgets are Android-only. */
private val notForWeb = setOf(":import:zenmoney", ":feature:import", ":feature:widgets")
