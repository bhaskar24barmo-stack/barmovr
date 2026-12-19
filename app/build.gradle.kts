import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

// Optional release signing: create keystore.properties in the project root (see README).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.barmo.vr"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.barmo.vr"
        minSdk = 26      // Android 8.0. The real OS version is detected at runtime.
        targetSdk = 34
        versionCode = 3
        versionName = "1.0.1"

        // The Vivo Y28 5G is arm64. Remove this line if you also want x86 emulator support.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    androidResources { noCompress += listOf("task", "tflite") }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug { isDebuggable = true }
        release {
            // Set both to true to shrink the APK (proguard-rules.pro already has MediaPipe keep rules).
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    implementation("com.google.mediapipe:tasks-vision:0.10.14")

    val room = "2.6.1"
    implementation("androidx.room:room-runtime:$room")
    ksp("androidx.room:room-compiler:$room")

    testImplementation("junit:junit:4.13.2")
}

// Downloads the MediaPipe hand model once (needs internet at build time).
// If it cannot be downloaded, the app still builds and runs; hand tracking is disabled
// and touch/gaze controls are used instead. You can also copy the file in by hand to
// app/src/main/assets/hand_landmarker.task
val handModel = file("src/main/assets/hand_landmarker.task")
tasks.register("downloadHandModel") {
    onlyIf { !handModel.exists() }
    doLast {
        try {
            handModel.parentFile.mkdirs()
            URI("https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task")
                .toURL().openStream().use { input -> handModel.outputStream().use { out -> input.copyTo(out) } }
            logger.lifecycle("Downloaded hand_landmarker.task (${handModel.length()} bytes)")
        } catch (e: Exception) {
            handModel.delete()
            logger.warn("WARNING: could not download hand model (${e.message}). Hand tracking will be disabled.")
        }
    }
}
tasks.named("preBuild").configure { dependsOn("downloadHandModel") }
