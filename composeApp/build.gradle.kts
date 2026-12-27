import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.KotlinHierarchyTemplate
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.moneta.kmp.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    // Android and desktop: the Zen-money import and the background sync, which the browser has not.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyHierarchyTemplate(KotlinHierarchyTemplate.default) {
        common {
            group("nonWeb") {
                withCompilations { it.platformType == KotlinPlatformType.jvm || it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.model)
            implementation(projects.core.database)
            implementation(projects.core.navigation)
            implementation(projects.core.designsystem)
            implementation(projects.core.rates)
            implementation(projects.core.budget)

            implementation(projects.feature.operations)
            implementation(projects.feature.accounts)
            implementation(projects.feature.debts)
            implementation(projects.feature.categories)
            implementation(projects.feature.currency)
            implementation(projects.feature.budget)
            implementation(projects.feature.analytics)
            implementation(projects.feature.reconcile)
            implementation(projects.feature.backup)
            implementation(projects.feature.sync)
            implementation(projects.feature.update)
            implementation(projects.feature.reminders)

            implementation(projects.sync.client)

            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.androidx.navigation.compose)
            implementation(libs.androidx.navigationevent.compose)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
        }
        getByName("nonWebMain").dependencies {
            implementation(projects.feature.import)
            implementation(projects.import.zenmoney)
        }
        getByName("desktopTest").dependencies {
            // `ImageComposeScene` of the shell tests.
            implementation(compose.desktop.currentOs)
            implementation(libs.sqldelight.sqlite.driver)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
