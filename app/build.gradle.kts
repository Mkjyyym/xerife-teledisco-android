import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "tech.xerife.teledisco"
    compileSdk = 35

    defaultConfig {
        applicationId = "tech.xerife.teledisco"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        // TDLib ships native libraries inside its AAR: keep only the ABIs we support.
        // Passing -PabiFilter=arm64-v8a produces a single-ABI build, which is roughly
        // half the size and is what the release assets ship.
        ndk {
            val abiFilter = (project.findProperty("abiFilter") as String?)?.trim().orEmpty()
            abiFilters += if (abiFilter.isEmpty()) {
                listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            } else {
                listOf(abiFilter)
            }
        }
    }

    // Optional CI signing: GitHub workflow injects KEYSTORE_BASE64 / KEYSTORE_PASSWORD /
    // KEYSTORE_ALIAS / KEY_ALIAS_PASSWORD; without them the release build falls back
    // to the debug key so the APK stays installable.
    signingConfigs {
        create("ci") {
            val b64 = System.getenv("KEYSTORE_BASE64")
            if (!b64.isNullOrBlank()) {
                val ksFile = File.createTempFile("ci-signing", ".jks")
                ksFile.writeBytes(Base64.getDecoder().decode(b64))
                storeFile = ksFile
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KEYSTORE_ALIAS") ?: "xerife"
                keyPassword = System.getenv("KEY_ALIAS_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val ciKs = System.getenv("KEYSTORE_BASE64")
            signingConfig = if (!ciKs.isNullOrBlank()) signingConfigs.getByName("ci") else signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
        }
        jniLibs {
            // Keep .so files compressed on disk; TDLib AARs ship aligned native libs.
            useLegacyPackaging = false
        }
    }

    sourceSets {
        // Make the default (Arabic) strings the single source of truth; values-ar
        // carries the identical Arabic resource set for explicit ar locale matching.
        getByName("main").res.srcDirs("src/main/res")
    }
}

dependencies {
    // AndroidX core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    // Compose (BOM-managed)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.text.google.fonts)
    debugImplementation(libs.compose.ui.tooling)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.androidx.compiler)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // WorkManager
    implementation(libs.work.runtime.ktx)

    // DataStore + encrypted storage
    implementation(libs.datastore.preferences)
    implementation(libs.security.crypto)

    // Media3 (ExoPlayer + DataSource + PlayerView)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource)

    // Kotlinx
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Telegram TDLib: AAR contains libtdjson.so for all listed ABIs.
    implementation(libs.tdlib.android)
}
