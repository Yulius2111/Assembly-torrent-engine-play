plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    // Satu modul untuk UI (com.stremio.v3) dan engine KataKlik (com.gidic.app).
    namespace = "com.stremio.v3"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.stremio.v3"
        minSdk = 26
        // targetSdk 28: wajib agar Android 10+ mengizinkan menjalankan binary TorrServer dari data app (engine KataKlik).
        targetSdk = 28
        versionCode = 500
        versionName = "1.0"
        // Hanya ARM 64-bit. LibVLC + libtorrent membawa banyak ABI kalau tidak dibatasi.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Lint "ExpiredTargetSdkVersion" hanya aturan Google Play; app ini sengaja targetSdk 28 dan tidak dipublikasikan ke Play.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    signingConfigs {
        create("v3") {
            storeFile = file("stremio-v3.keystore")
            storePassword = "stremiov3"
            keyAlias = "stremiov3"
            keyPassword = "stremiov3"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false   // jlibtorrent (SWIG/JNI) dan LibVLC tidak boleh di-shrink
            signingConfig = signingConfigs.getByName("v3")
        }
        getByName("debug") { signingConfig = signingConfigs.getByName("v3") }
    }
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("META-INF/*.version", "META-INF/AL2.0", "META-INF/LGPL2.1") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api"
    }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}
dependencies {
    // --- UI (stremio-web di WebView) ---
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-37")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-37")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.frostwire:jlibtorrent:1.2.0.18")
    implementation("com.frostwire:jlibtorrent-android-arm64:1.2.0.18")

    // --- Engine KataKlik (Compose + LibVLC + ML Kit) ---
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.videolan.android:libvlc-all:3.6.0")
    implementation("com.google.mlkit:translate:17.0.3")
}
