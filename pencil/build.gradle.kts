plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bobos.pencil"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bobos.pencil"
        // SLG-W09 runs HarmonyOS 4.3 on an Android 12 base (API 31/32).
        minSdk = 31
        targetSdk = 31
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    // Same fixed key CI keeps in its cache, so a new probe installs over the old one.
    val bobosKey = System.getenv("BOBOS_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (bobosKey != null) {
            create("bobos") {
                storeFile = bobosKey
                storePassword = System.getenv("BOBOS_KEYSTORE_PASSWORD") ?: "bobos-tablet"
                keyAlias = "bobos"
                keyPassword = System.getenv("BOBOS_KEYSTORE_PASSWORD") ?: "bobos-tablet"
            }
        }
    }

    buildTypes {
        // Not shrunk, not debuggable: frame numbers should look like a real build's.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("bobos") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }

    lint {
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
        abortOnError = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
}
