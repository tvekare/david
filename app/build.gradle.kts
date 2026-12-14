plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.david"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.david"
        minSdk = 26
        // Everything exec'd lives in nativeLibraryDir (jniLibs), so the modern target
        // is fine: nothing runs out of filesDir. See README before changing this.
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1"

        ndk { abiFilters += listOf("arm64-v8a") }
    }

    packaging {
        // Extract native libs so libnode.so lands in nativeLibraryDir as a real file
        // with an exec bit, instead of being loaded out of the compressed APK.
        jniLibs { useLegacyPackaging = true }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
