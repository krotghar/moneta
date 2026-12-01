plugins {
    alias(libs.plugins.moneytracker.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.import.zenmoney)
            implementation(libs.androidx.navigationevent.compose)
        }
        getByName("desktopMain").dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            // Only for the `live` preview window: it runs the flow on a temporary database.
            implementation(projects.core.database)
            implementation(projects.core.rates)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

compose.desktop {
    application {
        mainClass = "app.moneytracker.feature.imports.preview.ImportPreviewMainKt"
    }
}
