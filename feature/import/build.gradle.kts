plugins {
    alias(libs.plugins.moneytracker.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.import.zenmoney)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
