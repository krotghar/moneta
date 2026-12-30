plugins {
    alias(libs.plugins.moneta.kmp.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        androidResources {
            enable = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.model)
            implementation(projects.core.budget)
            implementation(projects.core.analytics)
            implementation(projects.core.designsystem)
            implementation(projects.core.navigation)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        iosMain.dependencies {
            implementation(projects.feature.budget)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(projects.feature.backup)
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.androidx.glance.appwidget)
            implementation(libs.androidx.glance.material3)
            implementation(libs.androidx.datastore.preferences)
            implementation(libs.androidx.work.runtime)
            implementation(libs.androidx.activity.compose)
        }
    }
}
