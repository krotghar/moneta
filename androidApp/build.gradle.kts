import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Папка приватных настроек сборки (подпись, вшитый адрес сервера): local.properties -> moneta.signing.dir,
// иначе env MONETA_SIGNING_DIR, иначе ~/.moneta-private/signing. Содержимое файлов нигде не выводится.
val userHome: String = System.getProperty("user.home")

fun String.expandHome(): String = if (this == "~" || startsWith("~/")) userHome + substring(1) else this

val signingDir: File = run {
    val localFile = rootProject.file("local.properties")
    val fromLocal = if (localFile.isFile) {
        Properties().apply { localFile.inputStream().use { load(it) } }.getProperty("moneta.signing.dir")
    } else {
        null
    }
    val raw = fromLocal?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable("MONETA_SIGNING_DIR").orNull?.takeIf { it.isNotBlank() }
        ?: "$userHome/.moneta-private/signing"
    File(raw.trim().expandHome())
}

fun loadProps(name: String): Properties? {
    val file = File(signingDir, name)
    if (!file.isFile) return null
    return Properties().apply { file.inputStream().use { load(it) } }
}

val keystoreProps: Properties? = loadProps("keystore.properties")
val serverProps: Properties? = loadProps("server.properties")

fun Properties.requireField(file: String, field: String): String =
    getProperty(field)?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw GradleException("В $file пустое или отсутствует поле $field")

val builtInServerUrl: String? = serverProps?.getProperty("syncServerUrl")?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

if (builtInServerUrl != null) {
    if (builtInServerUrl.any { it == '"' || it == '\\' || it.isWhitespace() }) {
        throw GradleException("syncServerUrl в server.properties содержит недопустимые символы (кавычка, обратная косая черта или пробел)")
    }
    val isHttps = builtInServerUrl.startsWith("https://")
    val isHttp = builtInServerUrl.startsWith("http://")
    if (!isHttps && !isHttp) {
        throw GradleException("syncServerUrl в server.properties должен начинаться с https://")
    }
}

android {
    namespace = "app.moneta.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "app.moneta"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 20
        versionName = "0.5.4"
        buildConfigField("String", "DEFAULT_SERVER_URL", "null")
    }

    buildFeatures {
        buildConfig = true
    }

    if (keystoreProps != null) {
        signingConfigs {
            create("release") {
                val storeFileName = keystoreProps.requireField("keystore.properties", "storeFile")
                val jks = File(signingDir, storeFileName)
                if (!jks.isFile) throw GradleException("Файл ключа из поля storeFile в keystore.properties не найден")
                storeFile = jks
                storePassword = keystoreProps.requireField("keystore.properties", "storePassword")
                keyAlias = keystoreProps.requireField("keystore.properties", "keyAlias")
                keyPassword = keystoreProps.requireField("keystore.properties", "keyPassword")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreProps != null) signingConfig = signingConfigs.getByName("release")
            if (builtInServerUrl != null && builtInServerUrl.startsWith("https://")) {
                buildConfigField("String", "DEFAULT_SERVER_URL", "\"$builtInServerUrl\"")
            }
        }
        debug {
            if (builtInServerUrl != null) buildConfigField("String", "DEFAULT_SERVER_URL", "\"$builtInServerUrl\"")
        }
    }
}

dependencies {
    implementation(projects.composeApp)
    implementation(projects.core.database)
    implementation(projects.feature.widgets)
    implementation(projects.feature.reminders)
    implementation(project.dependencies.platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
}

// Release допускает только https://; debug — и http:// (эмулятор на хосте). Падаем при сборке release, а не при настройке.
val releaseNeedsHttps: Boolean = builtInServerUrl != null && !builtInServerUrl.startsWith("https://")
tasks.matching { it.name == "generateReleaseBuildConfig" }.configureEach {
    val failed = releaseNeedsHttps
    // Вход задачи: смена флага не даёт UP-TO-DATE/FROM-CACHE обхода проверки.
    inputs.property("releaseNeedsHttps", failed)
    doFirst {
        if (failed) throw GradleException("syncServerUrl в server.properties должен начинаться с https://")
    }
}

// App Links: https://<корень домена>/join открывает приложение (мессенджеры не делают ссылками moneta://). Корень —
// адрес синка без «sync.»; манифест с фильтром собирается в build/ только при https-адресе, в git адреса нет.
val appLinksHost: String? = builtInServerUrl
    ?.takeIf { it.startsWith("https://") }
    ?.removePrefix("https://")
    ?.substringBefore('/')
    ?.substringBefore(':')
    ?.takeIf { it.startsWith("sync.") && it.length > "sync.".length }
    ?.removePrefix("sync.")
/** Манифест-наложение с intent-filter App Links; выход задачи — кэш конфигурации и `clean` его не теряют. */
abstract class AppLinksManifestTask : DefaultTask() {
    @get:Input
    abstract val host: Property<String>

    @get:OutputFile
    abstract val manifest: RegularFileProperty

    @TaskAction
    fun write() {
        manifest.get().asFile.writeText(
            """
            |<?xml version="1.0" encoding="utf-8"?>
            |<manifest xmlns:android="http://schemas.android.com/apk/res/android">
            |    <application>
            |        <activity android:name=".MainActivity" android:exported="true">
            |            <intent-filter android:autoVerify="true">
            |                <action android:name="android.intent.action.VIEW" />
            |                <category android:name="android.intent.category.DEFAULT" />
            |                <category android:name="android.intent.category.BROWSABLE" />
            |                <data android:scheme="https" android:host="${host.get()}" android:path="/join" />
            |            </intent-filter>
            |        </activity>
            |    </application>
            |</manifest>
            |""".trimMargin(),
        )
    }
}

if (appLinksHost != null) {
    val appLinksManifest = tasks.register<AppLinksManifestTask>("generateAppLinksManifest") {
        host.set(appLinksHost)
        manifest.set(layout.buildDirectory.file("generated/appLinks/AndroidManifest.xml"))
    }
    androidComponents {
        onVariants { variant -> variant.sources.manifests.addGeneratedManifestFile(appLinksManifest, AppLinksManifestTask::manifest) }
    }
}
