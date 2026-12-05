plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bobos.shell"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bobos.shell"
        // SLG-W09 runs HarmonyOS 4.3 on an Android 12 base (API 31/32).
        minSdk = 31
        targetSdk = 31
        // CI numbers every build, so each new APK is a newer version of the one before.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    // One fixed key for every tablet build (CI keeps it in its cache), so a new
    // APK installs over the old one. Without it, builds use the machine's debug key.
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
        debug {
            isMinifyEnabled = false
        }
        // The build that goes on the tablet: shrunk and optimized, signed with the fixed
        // Bob OS key when CI provides it, so it installs as an update over older builds.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("bobos") ?: signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/*.md", "META-INF/native-image/**",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        // Sideloaded, single-device app: targetSdk is pinned to the device on purpose.
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi", "QueryAllPackagesPermission")
        abortOnError = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Bob OS talks ADB to itself (127.0.0.1:5555) to restart Bob Power without a computer.
    implementation("dev.mobile:dadb:2.0.0")
    implementation("androidx.autofill:autofill:1.1.0")
    // Claude assistant: the official Anthropic Java SDK (works from Kotlin).
    implementation("com.anthropic:anthropic-java:3.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
