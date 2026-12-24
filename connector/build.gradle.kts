import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    api(projects.sync.protocol)
    implementation(projects.sync.client)
    implementation(projects.core.database)
    implementation(projects.core.model)
    implementation(projects.core.budget)
    implementation(projects.core.analytics)
    implementation(projects.core.rates)
    implementation(project.dependencies.platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.ktor.server.core)
    implementation(libs.mcp.kotlin.server)

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.logback.classic)
    // Запись на настоящем ServerConnectorBackend с Postgres: пишущие инструменты видны только отсюда.
    testImplementation(projects.server)
    testImplementation(libs.zonky.embedded.postgres)
    testImplementation(platform(libs.zonky.postgres.binaries.bom))
    testRuntimeOnly(libs.zonky.postgres.binaries.darwin.arm64v8)
    testRuntimeOnly(libs.zonky.postgres.binaries.darwin.amd64)
    testRuntimeOnly(libs.zonky.postgres.binaries.linux.amd64)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
