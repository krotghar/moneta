plugins {
    alias(libs.plugins.moneta.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.core.database)
            api(projects.sync.protocol)
            implementation(projects.core.rates)
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.encoding)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.work.runtime)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.sqldelight.sqlite.driver)
            implementation(projects.core.budget)
            implementation(projects.core.analytics)
            implementation(projects.server)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.netty)
            implementation(libs.zonky.embedded.postgres)
            implementation(project.dependencies.platform(libs.zonky.postgres.binaries.bom))
            runtimeOnly(libs.zonky.postgres.binaries.darwin.arm64v8)
            runtimeOnly(libs.zonky.postgres.binaries.darwin.amd64)
            runtimeOnly(libs.zonky.postgres.binaries.linux.amd64)
        }
    }
}

tasks.withType<Test>().configureEach {
    listOf("moneta.live.url", "moneta.live.secret").forEach { key ->
        providers.gradleProperty(key).orNull?.let { systemProperty(key, it) }
    }
}
