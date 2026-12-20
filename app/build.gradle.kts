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
        versionCode = 12
        versionName = "2026.12.12"
    }
    buildTypes.getByName("debug").applicationIdSuffix = ".debug"
    val signingFile = System.getenv("INNER_KEYSTORE")
    if (!signingFile.isNullOrBlank()) {
        val production = signingConfigs.create("production") {
            storeFile = file(signingFile)
            storePassword = System.getenv("INNER_STORE_PASSWORD")
            keyAlias = System.getenv("INNER_KEY_ALIAS")
            keyPassword = System.getenv("INNER_KEY_PASSWORD")
        }
        buildTypes.getByName("release").signingConfig = production
    }
    buildFeatures { buildConfig = true }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core:1.15.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
