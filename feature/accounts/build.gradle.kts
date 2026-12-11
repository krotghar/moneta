plugins {
    alias(libs.plugins.moneta.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.rates)
            implementation(projects.core.budget)
            implementation(libs.androidx.navigationevent.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopMain").dependencies {
            // Only for the preview app with an in-memory database (`./gradlew :feature:accounts:run`).
            implementation(projects.core.database)
            implementation(libs.sqldelight.sqlite.driver)
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
        }
        getByName("desktopTest").dependencies {
            implementation(projects.core.database)
            implementation(libs.sqldelight.sqlite.driver)
        }
    }
}

compose.desktop {
    application {
        mainClass = "app.moneta.feature.accounts.preview.AccountsPreviewMainKt"
    }
}
