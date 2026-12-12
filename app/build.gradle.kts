import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version ka ek hi source: version.properties (CI release par -Psara.versionCode / -Psara.versionName se override hota hai)
val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val appVersionCode: Int = (project.findProperty("sara.versionCode") as String?)?.toIntOrNull()
    ?: versionProps.getProperty("VERSION_CODE", "28").toInt()
val appVersionName: String = (project.findProperty("sara.versionName") as String?)
    ?: versionProps.getProperty("VERSION_NAME", "9.7")

// Persistent signing key: sirf tab jab CI ya tum SARA_KEYSTORE_FILE set karo. Warna (Termux build) pehle jaisa hi.
val ksFile: String? = System.getenv("SARA_KEYSTORE_FILE")

android {
    namespace = "com.sara.assistant"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.sara.assistant"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
    }
    if (ksFile != null) {
        signingConfigs {
            create("persistent") {
                storeFile = file(ksFile)
                storePassword = System.getenv("SARA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SARA_KEY_ALIAS")
                keyPassword = System.getenv("SARA_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (ksFile != null) signingConfig = signingConfigs.getByName("persistent")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (ksFile != null) signingConfig = signingConfigs.getByName("persistent")
        }
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.core:core:1.12.0")
}
