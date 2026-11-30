plugins {
    alias(libs.plugins.moneytracker.kmp.compose)
}

kotlin {
    android {
        androidResources {
            enable = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            implementation(libs.compose.components.resources)
        }
        getByName("desktopMain").dependencies {
            implementation(compose.desktop.currentOs)
        }
    }
}

compose.resources {
    packageOfResClass = "app.moneytracker.core.designsystem.resources"
}

compose.desktop {
    application {
        mainClass = "app.moneytracker.core.designsystem.showcase.ShowcaseMainKt"
    }
}
