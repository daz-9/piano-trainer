plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.daz.pianotrainer"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.daz.pianotrainer"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("dev.atsushieno:ktmidi:0.12.0")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    // Uses Compose BOM 2024.12.01 (material3 1.3.1) for compileSdk 35 / AGP 8.7.3.
    // Bump AGP + compileSdk to 37 together when adopting material3:1.5.0 (M3E) in Step 3.
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}

// ktmidi:0.12.0 transitively bumps androidx.core to 1.18.0 (requires compileSdk 36 / AGP 8.9.1).
// Pin back to 1.15.0 until we bump AGP + compileSdk together for M3E (material3:1.5.0).
configurations.all {
    resolutionStrategy {
        force("androidx.core:core:1.15.0", "androidx.core:core-ktx:1.15.0")
    }
}
