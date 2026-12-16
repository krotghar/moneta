plugins {
    alias(libs.plugins.moneta.kmp.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.coroutines.core)
            implementation(libs.bignum)
        }
        getByName("wasmJsMain").dependencies {
            implementation(npm("@js-joda/timezone", "2.22.0"))
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
