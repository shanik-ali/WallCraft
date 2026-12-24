plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.promaxx.wallpaper"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.wallcraft.prostudio"
        minSdk = 30
        targetSdk = 36
        versionCode = 10400
        versionName = "1.4.0"
        // MediaPipe ships native libraries for each CPU type; keep only the ones that matter.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // One flavor, kept so the build variant is still called wallpaperDebug / wallpaperRelease.
    // (A Steam Workshop flavor was removed for now; see the parked zip if you want it back.)
    flavorDimensions += "feature"
    productFlavors {
        create("wallpaper") { dimension = "feature" }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")   // signed with the debug key so the release APK installs
            isMinifyEnabled = false   // keep off until tested
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true   // newer Java APIs on Android 8.x
    }

    androidResources {
        noCompress += "tflite"   // the model file must stay uncompressed
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.mediapipe:tasks-vision:0.10.29")   // subject cutout (on-device)
}
