plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "store.v4rs.innercircle"
    compileSdk = 35

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "store.v4rs.innercircle"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "2026.12.4"
    }
    buildFeatures { buildConfig = true }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation("androidx.core:core:1.15.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
