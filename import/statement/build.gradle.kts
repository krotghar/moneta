plugins {
    alias(libs.plugins.moneta.kmp.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.model)
            implementation(libs.kotlinx.datetime)
        }
    }
}

tasks.named<Test>("desktopTest") {
    if (project.hasProperty("statementLocalRun")) {
        include("**/localrun/**")
    } else {
        exclude("**/localrun/**")
    }
}
