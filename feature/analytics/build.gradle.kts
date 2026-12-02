plugins {
    alias(libs.plugins.moneytracker.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.analytics)
        }
        getByName("desktopMain").dependencies {
            // Only for the preview app with an in-memory database (`./gradlew :feature:analytics:run`).
            implementation(projects.core.database)
            implementation(libs.sqldelight.sqlite.driver)
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
        }
    }
}

compose.desktop {
    application {
        mainClass = "app.moneytracker.feature.analytics.preview.AnalyticsPreviewMainKt"
    }
}
