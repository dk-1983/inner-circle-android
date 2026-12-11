plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "store.v4rs.innercircle"
    compileSdk = 35

    defaultConfig {
        applicationId = "store.v4rs.innercircle"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "2026.12.1"
    }
    buildFeatures { buildConfig = true }
}
