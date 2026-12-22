plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.ginger.client"
    compileSdk = 34
    ndkVersion = "26.1.10909125"

    defaultConfig {
        applicationId = "com.ginger.client"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DGINGER_WITH_RUST=OFF", "-DANDROID_STL=c++_shared")
                cppFlags += listOf("-std=c++20", "-fexceptions", "-frtti")
            }
        }
    }

    // Release signing is fed from the environment (or -P flags) so the key never lives in
    // the tree. Without it the release variant simply stays unsigned instead of failing
    // the build, which keeps CI's debug-only job working.
    val releaseStore = System.getenv("GINGER_KEYSTORE") ?: providers.gradleProperty("GINGER_KEYSTORE").orNull
    signingConfigs {
        if (releaseStore != null) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("GINGER_KEYSTORE_PASSWORD") ?: providers.gradleProperty("GINGER_KEYSTORE_PASSWORD").orNull
                keyAlias = System.getenv("GINGER_KEY_ALIAS") ?: providers.gradleProperty("GINGER_KEY_ALIAS").orNull ?: "gingerclient"
                keyPassword = System.getenv("GINGER_KEY_PASSWORD") ?: providers.gradleProperty("GINGER_KEY_PASSWORD").orNull ?: storePassword
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseStore != null) signingConfig = signingConfigs.getByName("release")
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
        aidl = true
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            // Stubbed android.* calls return defaults instead of throwing, so classes that
            // log or read a preference can be exercised on the JVM.
            isReturnDefaultValues = true
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../native/ginger_core/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    // Experimental in-process host: attach Roblox's activity in Ginger's process.
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-graphics")
}

// Build the Rust preloader (libginger_preloader.so) into jniLibs before assembly.
// Skips cleanly when cargo / cargo-ndk are absent so the UI can still be built.
val buildRustPreloader by tasks.registering(Exec::class) {
    workingDir = rootProject.projectDir
    commandLine("bash", "scripts/build-rust.sh")
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(buildRustPreloader)
}
