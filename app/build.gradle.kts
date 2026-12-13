plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.tourguide"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.tourguide"
        minSdk = 24
        targetSdk = 34
        // Every GitHub Actions build gets the next number automatically (the run number): 1.1, 1.2, 1.3 ...
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "1.$build"
        // The translator's key comes from the GitHub secret ANTHROPIC_API_KEY while building (never from the repository).
        val translatorKey = (System.getenv("ANTHROPIC_API_KEY") ?: "").trim().replace("\"", "")
        buildConfigField("String", "ANTHROPIC_API_KEY", "\"$translatorKey\"")
        // Tablets and phones use ARM processors; leaving out the PC versions of the translation engine makes the app much smaller.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // One fixed signing key for every build, so each new APK installs as an update over the old one.
    // The key is NOT in this repository: GitHub Actions supplies it from its secret settings
    // (KEYSTORE_FILE = path of the decoded key file, KEYSTORE_PASSWORD). Without it, Android's temporary debug key is used.
    val keystoreFile = System.getenv("KEYSTORE_FILE")
    val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
    val fixedKey = if (keystoreFile != null && keystorePassword != null) {
        signingConfigs.create("tourguide") {
            storeFile = file(keystoreFile)
            storePassword = keystorePassword
            keyAlias = "tourguide"
            keyPassword = keystorePassword
        }
    } else null

    buildTypes {
        release {
            // Smaller app: unused code and resources are removed.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = fixedKey ?: signingConfigs.getByName("debug")
        }
        debug {
            // The full-size fallback build; signed with the same key when there is one.
            if (fixedKey != null) signingConfig = fixedKey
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
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Offline translation of the tour's descriptions and captions (models are downloaded on first use).
    implementation("com.google.mlkit:translate:17.0.3")
}
