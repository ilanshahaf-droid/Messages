plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.ilan.messages"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ilan.messages"
        minSdk = 26
        targetSdk = 35
        versionCode = 33
        versionName = "3.0.5"
    }

    // Fixed keystore so every CI build has the same signature (updates install over the old version)
    signingConfigs {
        getByName("debug") {
            // private signing key, given by the CI from GitHub secrets (never stored in the repository).
            // Without it (local builds) Android's own per-computer debug key is used.
            System.getenv("ILAN_KEYSTORE")?.let { ks ->
                storeFile = file(ks)
                storePassword = System.getenv("ILAN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ILAN_KEY_ALIAS") ?: "ilanapps"
                keyPassword = System.getenv("ILAN_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        // The published APK is a release build: not debuggable (no debugger/run-as access to the app's data).
        // Still signed with the same key as before so it installs as an update over the existing app and keeps
        // the default-SMS role. Moving to a private key is a separate, planned step.
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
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
    buildFeatures { compose = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
}
