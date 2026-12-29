plugins {
    alias(libs.plugins.moneta.kmp.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
        }
        // The in-memory database of the tests of core:database.
        val testDriver = rootProject.file("core/database/src/testDriver")
        commonTest { kotlin.srcDir(testDriver.resolve("commonTest")) }
        iosTest { kotlin.srcDir(testDriver.resolve("iosTest")) }
        getByName("desktopTest").kotlin.srcDir(testDriver.resolve("desktopTest"))
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
            implementation(projects.core.database)
        }
        iosTest.dependencies {
            implementation(libs.sqldelight.native.driver)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
    }
}
