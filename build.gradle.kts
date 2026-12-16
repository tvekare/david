plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 brings Kotlin support with it; only the Compose compiler plugin is still separate.
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    id("com.diffplug.spotless") version "6.25.0" apply false
}
