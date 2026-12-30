plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Synthetic data for comparing and measuring the iOS app; the app itself has it only with `-Pmoneta.iosDemo=true`.
kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target -> target.binaries.all { linkerOpts("-lsqlite3") } }

    sourceSets {
        iosMain.dependencies {
            api(projects.core.model)
        }
        iosTest.dependencies {
            implementation(projects.core.database)
            implementation(projects.core.budget)
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
