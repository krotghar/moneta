plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

/** The framework of the iOS app: the shared modules and the graph that puts them together, [app.moneta.ios.MonetaCore]. */
kotlin {
    val shared = listOf(
        projects.core.model, projects.core.budget, projects.core.database, projects.core.rates, projects.core.analytics,
        projects.sync.protocol, projects.sync.client,
    )

    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "MonetaShared"
            isStatic = true
            binaryOption("bundleId", "app.moneta.shared")
            shared.forEach { export(it) }
        }
    }

    sourceSets {
        iosMain.dependencies {
            shared.forEach { api(it) }
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
        }
        iosTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
