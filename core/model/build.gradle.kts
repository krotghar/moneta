plugins {
    alias(libs.plugins.moneytracker.kmp.library)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.coroutines.core)
            implementation(libs.bignum)
        }
    }
}
