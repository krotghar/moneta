plugins {
    alias(libs.plugins.moneta.kmp.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.model)
            implementation(projects.core.database)
            implementation(projects.core.navigation)
            implementation(projects.core.designsystem)
            implementation(projects.core.rates)
            implementation(projects.core.budget)

            implementation(projects.feature.operations)
            implementation(projects.feature.accounts)
            implementation(projects.feature.debts)
            implementation(projects.feature.categories)
            implementation(projects.feature.currency)
            implementation(projects.feature.budget)
            implementation(projects.feature.analytics)
            implementation(projects.feature.import)
            implementation(projects.feature.reconcile)
            implementation(projects.feature.backup)
            implementation(projects.feature.sync)
            implementation(projects.feature.update)
            implementation(projects.feature.reminders)

            implementation(projects.import.zenmoney)
            implementation(projects.sync.client)

            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.androidx.navigation.compose)
            implementation(libs.androidx.navigationevent.compose)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
