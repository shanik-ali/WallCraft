plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.promaxx.wallpaper"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.promaxx.wallpaper"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // MediaPipe ships native libraries for each CPU type; keep only the ones that matter.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // wallpaper  = wallpaper + depth clock only (test this first)
    // withsteam  = the same, plus the separate Steam Workshop test screen
    flavorDimensions += "feature"
    productFlavors {
        create("wallpaper") { dimension = "feature" }
        create("withsteam") { dimension = "feature" }
    }

    buildTypes {
        release {
            isMinifyEnabled = false   // keep off until tested; JavaSteam/protobuf need keep rules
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
                "META-INF/io.netty.versions.properties",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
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

    // ---- Both flavors: wallpaper + depth clock ----
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.mediapipe:tasks-vision:0.10.29")   // subject cutout (on-device)

    // ---- withsteam flavor only: Steam Workshop download ----
    "withsteamImplementation"("in.dragonbra:javasteam:1.8.0")
    "withsteamImplementation"("in.dragonbra:javasteam-depotdownloader:1.8.0")
    "withsteamImplementation"("org.bouncycastle:bcprov-jdk18on:1.86")          // crypto JavaSteam needs
    // JavaSteam lists these two as compile-only, so the app must supply them:
    "withsteamImplementation"("org.tukaani:xz:1.12")
    "withsteamImplementation"("com.github.luben:zstd-jni:1.5.7-6@aar")         // Android uses the aar. -26 demands compileSdk 37, so pinned lower
    // JavaSteam types that appear in its public API; add others here if the compiler asks:
    "withsteamImplementation"("com.squareup.okio:okio:3.18.2")
    "withsteamImplementation"("com.google.protobuf:protobuf-java:4.31.1")
    "withsteamImplementation"("com.google.zxing:core:3.5.3")                   // draws the login QR code
}

// withsteam only: MediaPipe brings protobuf-javalite, JavaSteam brings full protobuf-java.
// Both contain the same classes, so keep only the full one (it includes the lite classes).
configurations.matching { it.name.startsWith("withsteam") }.configureEach {
    exclude(group = "com.google.protobuf", module = "protobuf-javalite")
    // Gradle takes the HIGHEST requested version, so JavaSteam asking for zstd-jni 1.5.7-26 beat my pin.
    // force() makes the pinned (older) version win.
    resolutionStrategy.force("com.github.luben:zstd-jni:1.5.7-6")
}

// The withsteam flavor is a test build (its Steam screen has its own launcher icon and is exported).
// Building a RELEASE of it needs a deliberate opt-in, so it cannot be shipped by accident:
//   ./gradlew assembleWithsteamRelease -PallowSteamRelease=true
tasks.matching { it.name == "assembleWithsteamRelease" || it.name == "bundleWithsteamRelease" }.configureEach {
    doFirst {
        if (project.findProperty("allowSteamRelease") != "true") {
            throw GradleException("withsteam is a test flavor and must not be released. Release the 'wallpaper' flavor, or pass -PallowSteamRelease=true if you really mean it.")
        }
    }
}
