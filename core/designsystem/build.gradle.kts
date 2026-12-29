plugins {
    alias(libs.plugins.moneta.kmp.compose)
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
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.navigationevent.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        iosMain.dependencies {
            // `IosScreen` keeps the view models of the sections.
            api(libs.androidx.lifecycle.viewmodel.compose)
        }
        getByName("desktopMain").dependencies {
            implementation(compose.desktop.currentOs)
        }
    }
}

compose.resources {
    packageOfResClass = "app.moneta.core.designsystem.resources"
}

compose.desktop {
    application {
        mainClass = "app.moneta.core.designsystem.showcase.ShowcaseMainKt"
    }
}
