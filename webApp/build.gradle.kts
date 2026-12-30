import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

// `-Pmoneta.webDemo=true`: the dev build with `?demo` (synthetic data); the distribution has no demo code.
val webDemo = providers.gradleProperty("moneta.webDemo").orNull == "true"

// sql.js is loaded by a <script> of the page, its wasm lies next to it.
val copySqlJs by tasks.registering(Copy::class) {
    dependsOn(rootProject.tasks.named("kotlinWasmNpmInstall"))
    from(rootProject.layout.buildDirectory.dir("wasm/node_modules/sql.js/dist")) {
        include("sql-wasm.js", "sql-wasm.wasm")
    }
    into(layout.buildDirectory.dir("sqlJs"))
}

// The version of the release, for the problem reports; it is raised in one place, androidApp.
val webVersion by tasks.registering {
    val version = providers.fileContents(rootProject.layout.projectDirectory.file("androidApp/build.gradle.kts")).asText
        .map { checkNotNull(Regex("""versionName = "(.+)"""").find(it)) { "No versionName in androidApp" }.groupValues[1] }
    val sources = layout.buildDirectory.dir("webVersion")
    inputs.property("version", version)
    outputs.dir(sources)
    doLast {
        sources.get().file("WebVersion.kt").asFile
            .writeText("package app.moneta.web\n\ninternal const val WEB_VERSION = \"${version.get()}\"\n")
    }
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("moneta")
        browser {
            commonWebpackConfig {
                outputFileName = "moneta.js"
            }
            // The distribution for /app goes without the source map of moneta.js.
            webpackTask {
                inputs.dir(layout.projectDirectory.dir("webpack")).withPathSensitivity(PathSensitivity.RELATIVE)
                if (mode == KotlinWebpackConfig.Mode.PRODUCTION) sourceMaps = false
            }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir(if (webDemo) "src/demo/kotlin" else "src/noDemo/kotlin")
            kotlin.srcDir(webVersion)
            resources.srcDir(copySqlJs)
            dependencies {
                implementation(projects.composeApp)
                implementation(projects.core.model)
                implementation(projects.core.database)
                implementation(projects.core.designsystem)
                implementation(projects.sync.client)
                implementation(libs.compose.runtime)
                implementation(libs.compose.ui)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(project.dependencies.platform(libs.koin.bom))
                implementation(libs.koin.core)
            }
        }
    }
}
