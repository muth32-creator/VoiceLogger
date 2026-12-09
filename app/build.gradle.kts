plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.voicelogger.app"
    compileSdk = 37 // Android 17

    defaultConfig {
        applicationId = "com.voicelogger.app"
        minSdk = 26      // Android 8.0
        targetSdk = 37   // Android 17 (latest)
        // On GitHub every build gets the next number automatically (1.0.3, 1.0.4, …),
        // which is how the app knows that an update is newer.
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"

        ndk {
            // Phones (64-bit and 32-bit ARM) + the Android Studio emulator (x86_64).
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // A fixed debug key, so every new APK installs as an update over the old one
    // (keeps your recordings and settings). It is only a test key, safe to share.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            // Vosk loads its native library through JNA, which needs it unpacked on disk.
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // ── Jetpack Compose (the UI) ──
    val composeBom = platform("androidx.compose:compose-bom:2026.04.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    // ── AndroidX basics ──
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // ── Background transcription jobs ──
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    // ── Voice Activity Detection: Silero VAD runs on ONNX Runtime ──
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    // ── Offline speech-to-text: Vosk ──
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")

    // ── Unit tests (run the recording-loop tests on your PC) ──
    testImplementation("junit:junit:4.13.2")
}
