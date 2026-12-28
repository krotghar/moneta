import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class KmpComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply(libs.pluginId("moneta-kmp-library"))
        pluginManager.apply(libs.pluginId("compose-multiplatform"))
        pluginManager.apply(libs.pluginId("compose-compiler"))

        extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                implementation(libs.library("compose-runtime"))
                implementation(libs.library("compose-foundation"))
                implementation(libs.library("compose-ui"))
                implementation(libs.library("compose-material3"))
            }
            // SwingThreadRule: for the tests that render.
            if (file("src/desktopTest").exists()) {
                sourceSets.getByName("desktopTest").kotlin.srcDir(rootProject.file("build-logic/compose-tests"))
            }
        }

        // Every frame a test renders is a native Skia image that only the GC frees, and the small Java heap rarely calls
        // for one: the process grew past 10 GB. glibc also keeps the freed images unless they are mapped one by one.
        tasks.withType<Test>().configureEach {
            jvmArgs("-XX:G1PeriodicGCInterval=1000")
            environment("MALLOC_MMAP_THRESHOLD_", "131072")
        }
    }
}
