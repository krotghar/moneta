pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        // The wasm build downloads Node.js, Yarn and Binaryen through Gradle.
        exclusiveContent {
            forRepository {
                ivy("https://nodejs.org/dist") {
                    name = "Node.js"
                    patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("org.nodejs", "node") }
        }
        exclusiveContent {
            forRepository {
                ivy("https://github.com/yarnpkg/yarn/releases/download") {
                    name = "Yarn"
                    patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("com.yarnpkg", "yarn") }
        }
        exclusiveContent {
            forRepository {
                ivy("https://github.com/WebAssembly/binaryen/releases/download") {
                    name = "Binaryen"
                    patternLayout { artifact("version_[revision]/[module]-version_[revision]-[classifier].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("com.github.webassembly", "binaryen") }
        }
    }
}

rootProject.name = "moneta"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":composeApp")
include(":androidApp")
include(":desktopApp")
include(":webApp")
include(":iosCompose")
include(":iosShared")
include(":iosDemo")

include(":core:model")
include(":core:database")
include(":core:navigation")
include(":core:designsystem")
include(":core:rates")
include(":core:budget")
include(":core:analytics")

include(":feature:operations")
include(":feature:accounts")
include(":feature:debts")
include(":feature:categories")
include(":feature:currency")
include(":feature:budget")
include(":feature:analytics")
include(":feature:import")
include(":feature:backup")
include(":feature:sync")
include(":feature:update")
include(":feature:reconcile")
include(":feature:widgets")
include(":feature:reminders")

include(":import:zenmoney")
include(":import:statement")

include(":sync:protocol")
include(":sync:client")

include(":server")
include(":connector")
