import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.library(alias: String): Provider<MinimalExternalModuleDependency> =
    findLibrary(alias).get()

internal fun VersionCatalog.versionInt(alias: String): Int =
    findVersion(alias).get().requiredVersion.toInt()

internal fun VersionCatalog.pluginId(alias: String): String =
    findPlugin(alias).get().get().pluginId

private val javaKeywords = setOf("import", "package", "class", "interface", "object")

/** `:import:zenmoney` -> `app.moneytracker.imports.zenmoney` (Java keywords are invalid in Android namespaces). */
internal fun Project.moduleNamespace(): String =
    "app.moneytracker." + path.removePrefix(":")
        .split(':')
        .joinToString(".") { segment ->
            val name = segment.replace('-', '_')
            if (name in javaKeywords) "${name}s" else name
        }
