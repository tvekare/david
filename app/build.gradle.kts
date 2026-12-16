plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.diffplug.spotless")
}

spotless {
    kotlin {
        target("src/**/*.kt")
        ktlint("1.4.1")
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktlint("1.4.1")
    }
}

/*
 * The tag is the single source of truth for both numbers. versionCode has to move for a release
 * to install over the previous one, and it must never move backwards, so it is derived from the
 * version rather than typed by hand.
 */
fun tagVersion(): Pair<String, Int> {
    val fromEnv = System.getenv("TAG")
    val tag =
        fromEnv?.takeIf { it.startsWith("v") }
            ?: runCatching {
                ProcessBuilder("git", "describe", "--tags", "--abbrev=0")
                    .directory(rootDir)
                    .start()
                    .inputStream
                    .bufferedReader()
                    .readText()
                    .trim()
                    .takeIf { it.startsWith("v") }
            }.getOrNull()
    val name = tag?.removePrefix("v") ?: "0.0.0"
    val parts = name.split(".").mapNotNull { it.toIntOrNull() }
    val code =
        (parts.getOrNull(0) ?: 0) * 1_000_000 +
            (parts.getOrNull(1) ?: 0) * 1_000 +
            (parts.getOrNull(2) ?: 0)
    return name to code
}

val (appVersionName, appVersionCode) = tagVersion()
android {
    namespace = "dev.david"
    compileSdk = 37

    lint {
        // arm64 only, deliberately: the runtime is built for it and a ChromeOS x86 build
        // would need a second bootstrap we do not ship.
        disable += "ChromeOsAbiSupport"
        // Dependency update suggestions are noise for a pinned, tested toolchain.
        disable += "GradleDependency"
    }

    defaultConfig {
        applicationId = "dev.david"
        // 30 is the floor for All-files access, which is how the agent reaches real
        // paths. Older devices would need a second, parallel permission path.
        minSdk = 30
        // Everything exec'd lives in nativeLibraryDir (jniLibs), so the modern target
        // is fine: nothing runs out of filesDir. See README before changing this.
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        create("release") {
            // Supplied by the release workflow or a local build. Never committed.
            val store = System.getenv("DAVID_KEYSTORE")
            if (store != null && file(store).isFile) {
                storeFile = file(store)
                storePassword = System.getenv("DAVID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DAVID_KEY_ALIAS")
                keyPassword = System.getenv("DAVID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            val signing = signingConfigs.getByName("release")
            if (signing.storeFile != null) signingConfig = signing
        }
    }
    packaging {
        // Extract native libs so libnode.so lands in nativeLibraryDir as a real file
        // with an exec bit, instead of being loaded out of the compressed APK.
        jniLibs { useLegacyPackaging = true }
    }

    buildFeatures { compose = true }

    androidResources {
        // runtime.zip is already compressed; deflating it again costs build time and gains
        // nothing.
        noCompress += "zip"
    }

    // The runtime is fetched, not committed: see tools/fetch-runtime.sh.
    sourceSets {
        getByName("main") {
            assets.srcDir("$rootDir/runtime/assets")
            jniLibs.srcDir("$rootDir/runtime/jniLibs")
        }
    }

    // Fail loudly rather than ship an APK with no runtime inside.
    tasks.named("preBuild") {
        doFirst {
            check(file("$rootDir/runtime/assets/runtime.zip").isFile) {
                "runtime/ is empty — run ./tools/fetch-runtime.sh"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.compose.ui:ui")
    implementation("org.jetbrains:markdown:0.7.18")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Real org.json for JVM unit tests; the android.jar stub throws "Stub!".
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
