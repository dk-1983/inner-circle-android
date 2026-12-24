plugins {
    id("com.google.gms.google-services") version "4.4.2" apply false
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

// Production config stays local. Debug builds have a different application ID.
if (file("src/release/google-services.json").isFile) {
    apply(plugin = "com.google.gms.google-services")
    tasks.matching { it.name == "processDebugGoogleServices" }.configureEach { enabled = false }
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
        versionCode = 19
        versionName = "2026.12.19"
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
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core:1.15.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
