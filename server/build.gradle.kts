import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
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

application {
    mainClass = "app.moneta.server.MainKt"
    applicationName = "server"
}

dependencies {
    implementation(projects.sync.protocol)
    implementation(projects.core.rates)
    implementation(projects.connector)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.rate.limit)
    implementation(libs.ktor.server.forwarded.header)
    implementation(libs.ktor.server.body.limit)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.flyway.core)
    implementation(libs.flyway.database.postgresql)
    implementation(libs.postgresql)
    implementation(libs.hikari)
    implementation(libs.logback.classic)

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(projects.core.budget)
    testImplementation(projects.core.analytics)
    testImplementation(projects.sync.client)
    testImplementation(projects.core.database)
    testImplementation(libs.mcp.kotlin.client)
    testImplementation(libs.sqldelight.sqlite.driver)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.client.cio)
    testImplementation(libs.zonky.embedded.postgres)
    testImplementation(platform(libs.zonky.postgres.binaries.bom))
    testRuntimeOnly(libs.zonky.postgres.binaries.darwin.arm64v8)
    testRuntimeOnly(libs.zonky.postgres.binaries.darwin.amd64)
    testRuntimeOnly(libs.zonky.postgres.binaries.linux.amd64)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    exclude("**/SmokeTest*")
    exclude("**/ReplicaBenchmark*")
}

// Замер реплики коннектора: холодный старт и память под ограничениями малого VPS; не входит в check.
// ./gradlew :server:connectorBenchmark
tasks.register<Test>("connectorBenchmark") {
    description = "Measures the cold start and memory of a connector replica."
    group = "verification"
    val testSourceSet = sourceSets.test.get()
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    useJUnitPlatform()
    include("**/ReplicaBenchmark*")
    outputs.upToDateWhen { false }
    jvmArgs("-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
    maxHeapSize = "512m"
    testLogging { showStandardStreams = true }
}

// Сценарий двух устройств против живого сервера (docker compose); не входит в check.
// ./gradlew :server:smokeTest -Dmoneta.smoke.url=http://127.0.0.1:8080 -Dmoneta.smoke.bootstrapSecret=<секрет из .env>
tasks.register<Test>("smokeTest") {
    description = "Runs the two-devices scenario against a running server."
    group = "verification"
    val testSourceSet = sourceSets.test.get()
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    useJUnitPlatform()
    include("**/SmokeTest*")
    outputs.upToDateWhen { false }
    listOf("moneta.smoke.url", "moneta.smoke.bootstrapSecret").forEach { name ->
        providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
    }
}
