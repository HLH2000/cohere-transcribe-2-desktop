plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cohere.transcribe.translator"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cohere.transcribe.translator"
        minSdk = 28
        targetSdk = 35
        versionCode = 9
        versionName = "1.7.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // Optimized exclusively for ARMv9 / MediaTek Dimensity 9200 (MT6985) and modern 64-bit Android devices
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("release.keystore")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "cohere2026"
            keyAlias = System.getenv("KEY_ALIAS") ?: "cohere_transcribe"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "cohere2026"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    testOptions {
        unitTests.all {
            it.maxHeapSize = "4096m"
        }
    }

    packaging {
        jniLibs {
            // Deflate-compress native .so inside APK (~57 MB -> ~24 MB download); extracted on install while preserving 16KB ELF 0x4000 alignment on Android 8-16
            useLegacyPackaging = true
            pickFirsts += listOf("lib/arm64-v8a/libc++_shared.so")
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/DEPENDENCIES",
                "/META-INF/INDEX.LIST",
                "/META-INF/FastDoubleParser-*",
                "/META-INF/third-party/**"
            )
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += setOf("GradleDependency", "NewerVersionAvailable")
    }
}

dependencies {
    implementation(project(":cohere-asr-core"))

    // On-device ONNX Runtime for Android (arm64-v8a, ARMv9 NEON/i8mm + XNNPACK + NNAPI)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    // On-device llama.cpp runtime for Qwen3.5 (0.8B / 2B / 4B) GGUF offline translation
    implementation("net.ladenthin:llama-android:6.0.0")

    // On-device offline translation & language ID (all 14 Cohere languages)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")

    // Networking for resumable model download & optional custom OpenAI/Cohere-compatible API translator
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // AndroidX & Coroutines
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Jetpack Compose Material 3
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    // Natives-only JAR (zero .class files) so unit tests can load real Qwen3.5 GGUF on Linux x86_64
    testRuntimeOnly("net.ladenthin:llama:6.0.0:cpu-linux-x86-64")
}
