plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// `-Pmoneta.iosDemo=true`: the invented family of the comparison instead of an empty database.
val demo = providers.gradleProperty("moneta.iosDemo").orNull == "true"

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "MonetaCompose"
            isStatic = true
            binaryOption("bundleId", "app.moneta.compose")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.iosShared)
            implementation(projects.core.model)
            implementation(projects.core.database)
            implementation(projects.core.rates)
            implementation(projects.core.budget)
            implementation(projects.core.analytics)
            api(projects.core.designsystem)
            api(projects.feature.operations)
            api(projects.feature.accounts)
            api(projects.feature.debts)
            api(projects.feature.categories)
            api(projects.feature.currency)
            api(projects.feature.budget)
            api(projects.feature.analytics)
            api(projects.feature.sync)
            api(projects.feature.backup)
            implementation(projects.feature.reminders)
            implementation(projects.feature.widgets)
            implementation(projects.sync.client)
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
        }
        iosMain {
            kotlin.srcDir(if (demo) "src/demo/kotlin" else "src/noDemo/kotlin")
            if (demo) dependencies { implementation(projects.iosDemo) }
        }
    }
}
