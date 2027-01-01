import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The key for release builds is not in this project: make-key.ps1 makes it in this folder. Without it a release build is not signed
val keyFolder = File(providers.gradleProperty("keyFolder").orNull ?: "${System.getProperty("user.home")}/Buizenbak-key")
val releasePassword = File(keyFolder, "key.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.reader().use(::load) }.getProperty("password") }

android {
    namespace = "nl.buizenbak.monitor"
    compileSdk = 37

    defaultConfig {
        applicationId = "nl.buizenbak.monitor"
        minSdk = 26             // Android 8
        // From 37 on, Android asks the user for permission to reach devices on the local network
        targetSdk = 36
        versionCode = 8
        versionName = "1.6.1"
    }
    signingConfigs {
        if (releasePassword != null) create("release") {
            storeFile = File(keyFolder, "buizenbak-release.p12")
            storePassword = releasePassword
            keyAlias = "buizenbak"
            keyPassword = releasePassword
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    testImplementation("junit:junit:4.13.2")
}
