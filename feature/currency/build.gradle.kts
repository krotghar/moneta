plugins {
    alias(libs.plugins.moneytracker.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.rates)
        }
        getByName("desktopMain").dependencies {
            implementation(compose.desktop.currentOs)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

compose.desktop {
    application {
        mainClass = "app.moneytracker.feature.currency.preview.CurrencyPreviewMainKt"
    }
}
