import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.moneta.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.rates)
            implementation(libs.androidx.navigationevent.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopTest").dependencies {
            implementation(projects.core.database)
            implementation(libs.sqldelight.sqlite.driver)
            implementation(compose.desktop.currentOs)
        }
    }
}

// The icons the import writes: a process of the simulator reads the files of the Mac.
tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_MONETA_ZEN_ICONS", rootProject.file("import/zenmoney/src/commonMain/kotlin/app/moneta/imports/zenmoney/mapper/ZenIcons.kt").path)
}
