plugins {
    alias(libs.plugins.moneytracker.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.budget)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopTest").dependencies {
            implementation(projects.core.database)
            implementation(libs.sqldelight.sqlite.driver)
        }
    }
}
