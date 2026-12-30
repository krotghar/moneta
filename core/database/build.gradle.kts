import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.moneta.kmp.library)
    alias(libs.plugins.sqldelight)
}

kotlin {
    wasmJs {
        browser {
            testTask {
                useKarma { useChromeHeadless() }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(project.dependencies.platform(libs.koin.bom))
            api(libs.koin.core)
            api(libs.sqldelight.coroutines)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.android.driver)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
        iosMain.dependencies {
            implementation(libs.sqldelight.native.driver)
        }
        getByName("wasmJsMain").dependencies {
            implementation(npm("sql.js", "1.13.0"))
        }
        // The in-memory database is shared with the tests of core:budget and core:analytics.
        val testDriver = rootProject.file("core/database/src/testDriver")
        commonTest { kotlin.srcDir(testDriver.resolve("commonTest")) }
        iosTest { kotlin.srcDir(testDriver.resolve("iosTest")) }
        getByName("desktopTest").kotlin.srcDir(testDriver.resolve("desktopTest"))
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

sqldelight {
    databases {
        create("MonetaDatabase") {
            packageName.set("app.moneta.core.database")
            schemaOutputDirectory.set(file("src/commonMain/sqldelight/databases"))
            verifyMigrations.set(true)
        }
    }
}

// The databases of the old schemas: a process of the simulator reads the files of the Mac.
tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_MONETA_SCHEMAS", file("src/commonMain/sqldelight/databases").path)
}
