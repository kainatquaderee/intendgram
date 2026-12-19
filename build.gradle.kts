// GeckoView 153 is the newest release that still builds against compileSdk 36
// (154+ needs AGP 9 / SDK 37), so the toolchain stays on AGP 8.13 + Gradle 8.13.
// Kotlin 2.4 matches the kotlin-stdlib GeckoView pulls in.
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
