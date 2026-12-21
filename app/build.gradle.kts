import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Release signing.
//
// Locally: keystore.properties at the repo root (git-ignored).
// CI:      the INTENDGRAM_KEYSTORE_* environment variables, set from repo secrets.
//
// If neither is present the release build still assembles for lint/tests; the
// packaging tasks are wired to fail only when a signed artifact is actually
// requested, so day-to-day work never needs the key.
// ---------------------------------------------------------------------------
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

data class Signing(val storeFile: File?, val storePassword: String, val keyAlias: String, val keyPassword: String)

val releaseSigning: Signing = run {
    val path = keystoreProps.getProperty("storeFile") ?: System.getenv("INTENDGRAM_KEYSTORE_PATH")
    val file = path?.let { rootProject.file(it) }
    Signing(
        storeFile = file?.takeIf { it.exists() },
        storePassword = keystoreProps.getProperty("storePassword")
            ?: System.getenv("INTENDGRAM_KEYSTORE_PASSWORD").orEmpty(),
        keyAlias = keystoreProps.getProperty("keyAlias")
            ?: System.getenv("INTENDGRAM_KEY_ALIAS").orEmpty(),
        keyPassword = keystoreProps.getProperty("keyPassword")
            ?: System.getenv("INTENDGRAM_KEY_PASSWORD").orEmpty(),
    )
}

android {
    namespace = "dev.intendgram"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.intendgram"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "0.2.6"
    }

    signingConfigs {
        create("release") {
            if (releaseSigning.storeFile != null) {
                storeFile = releaseSigning.storeFile
                storePassword = releaseSigning.storePassword
                keyAlias = releaseSigning.keyAlias
                keyPassword = releaseSigning.keyPassword
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // Deliberately keeps the release applicationId and versionName so a
            // debug install replaces (and is replaced by) the release one. The
            // signing key is what tells them apart.
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseSigning.storeFile != null) {
                signingConfig = signingConfigs.getByName("release")
            } else if (project.hasProperty("allowDebugSigning")) {
                signingConfig = signingConfigs.getByName("debug")
            } else {
                tasks.matching { it.name == "packageRelease" || it.name == "packageReleaseBundle" }.configureEach {
                    doFirst {
                        throw GradleException(
                            "No release signing key. Add keystore.properties, set the " +
                                "INTENDGRAM_KEYSTORE_* environment variables, or pass " +
                                "-PallowDebugSigning=true for a throwaway debug-signed release."
                        )
                    }
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = true
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion")
    }

    packaging {
        // GeckoView ships its native engine (libxul.so); it wants the extracted
        // (legacy) layout so the .so files are unpacked on install and dlopen'd.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }
}

// The latest GeckoView whose AAR metadata still allows compileSdk 36 (GeckoView
// 154+ declares minCompileSdk 37, which needs AGP 9 / Gradle 9). Kotlin 2.4 is
// required because GeckoView pulls kotlin-stdlib 2.3/2.4 transitively.
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    // androidx ceiling for AGP 8.13 / compileSdk 36: Compose 1.11.x, core 1.18,
    // lifecycle 2.10, activity 1.12. One bump past these demands AGP 9.1 + SDK 37.
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // The engine. Universal (all-ABI) build; it brings its own Gecko media stack
    // (androidx.media3 / ExoPlayer) with software H.264 fallback.
    implementation("org.mozilla.geckoview:geckoview:153.0.20260810162159")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
