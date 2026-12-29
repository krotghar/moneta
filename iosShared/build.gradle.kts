plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

/** The graph and the work of the iOS app, [app.moneta.ios.MonetaCore]; `:iosCompose` puts it into the framework. */
kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target -> target.binaries.all { linkerOpts("-lsqlite3") } }

    sourceSets {
        iosMain.dependencies {
            api(projects.core.model)
            api(projects.core.budget)
            api(projects.core.database)
            api(projects.core.rates)
            api(projects.core.analytics)
            api(projects.sync.client)
            api(project.dependencies.platform(libs.koin.bom))
            api(libs.koin.core)
        }
        iosTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
