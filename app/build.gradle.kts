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
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.intendgram"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.1.2"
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

    kotlinOptions {
        jvmTarget = "17"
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

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
