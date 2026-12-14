plugins {
    // No versions: declared in the root project's plugins block (see the note there).
    id("com.android.application")
    // No kotlin-android: AGP 9 compiles Kotlin itself and rejects that plugin.
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.zakyymuh.cut"

    // 37 is not optional: androidx requires it (see :motor).
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.zakyymuh.cut"
        // 26 like the other apps: the shared fonts are variable fonts.
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // The phone is arm64, and Moonshine's native speech engine is ~17 MB per ABI.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    // The committed debug key shared by every app here, so each CI build installs as an
    // upgrade. Debug keys are not secret; never ship with this.
    signingConfigs {
        getByName("debug") {
            storeFile = file("../app/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        // The phone gets the release build: debug Compose runs far slower, and the preview
        // stutters with it. Same key, so it installs over a debug build and keeps the drafts.
        // No shrinking: Moonshine's native code reads its Java classes by name.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Lint stays a separate concern; it must not block the phone build.
    lint {
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // Several native libraries ship their own copy of the C++ runtime.
            pickFirsts += "**/libc++_shared.so"
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ui"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Video: ExoPlayer for the preview, Transformer for the export.
    implementation(libs.media3.common)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.ui.compose)

    // English speech to text on the phone, for captions.
    implementation(libs.moonshine.voice)

    testImplementation(libs.junit)
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "failed", "skipped")
    }
}
