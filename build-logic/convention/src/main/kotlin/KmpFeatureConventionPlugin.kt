import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class KmpFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply(libs.pluginId("moneytracker-kmp-compose"))
        pluginManager.apply(libs.pluginId("kotlin-serialization"))

        extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                implementation(project(":core:model"))
                implementation(project(":core:navigation"))
                implementation(project(":core:designsystem"))
                implementation(project.dependencies.platform(libs.library("koin-bom")))
                implementation(libs.library("koin-compose"))
                implementation(libs.library("koin-compose-viewmodel"))
                implementation(libs.library("androidx-navigation-compose"))
                implementation(libs.library("androidx-lifecycle-viewmodel-compose"))
            }
        }
    }
}
