import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization) // JSON for the API calls
}

// Push notifications need the Firebase config for this app (google-services.json, downloaded from
// the Firebase console into composeApp/). Without it the app still builds; push is just off.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        androidMain.dependencies {
            // Guava comes in through Google's libraries; this version fixes GHSA-xxph-c9ww-hj94.
            implementation(libs.guava.android)
            implementation(libs.androidx.activity.compose)
            // Provides Dispatchers.Main on Android (used by viewModelScope).
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.ktor.client.okhttp)   // HTTP engine for Android
            implementation(libs.media3.exoplayer)     // the Editor's video player (ExoPlayer)
            implementation(libs.media3.ui)            // PlayerView: the surface the video is drawn on
            implementation(libs.work.runtime.ktx)     // WorkManager: uploads that survive closing the app
            implementation(libs.androidx.credentials)  // Google sign-in sheet (Credential Manager)
            implementation(libs.androidx.credentials.play.services)
            implementation(libs.googleid)              // Google ID tokens
            implementation(libs.billing.ktx)           // Google Play subscriptions (Pro)
            implementation(project.dependencies.platform(libs.firebase.bom))
            implementation(libs.firebase.messaging)    // push notifications (Firebase Cloud Messaging)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)   // HTTP engine for iOS (NSURLSession)
            implementation(libs.multiplatform.settings) // iOS Keychain access for the saved login
        }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.animation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.compose.material.icons.extended)
            implementation(compose.components.resources) // fonts in composeResources/
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)
            // Networking: talk to the Clipforge API in server/
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.turbine)
            implementation(libs.ktor.client.mock)     // fake HTTP responses in tests
        }
    }
}

android {
    namespace = "com.clipforge.app"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.clipforge.app"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0.0"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        getByName("release") {
            // R8 shrinks and optimizes the code: smaller APK, faster startup and smoother frames.
            // Always judge smoothness on a release build; debug builds of Compose are much slower.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key so a release build can be installed for testing.
            // Replace with a real signing config before publishing to the Play Store.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

compose.resources {
    // The generated Res class (Res.font.…) lives in this package.
    packageOfResClass = "com.clipforge.app.resources"
}

composeCompiler {
    // Domain models and read-only lists count as stable, so unchanged parts of a screen skip recomposition.
    stabilityConfigurationFiles.add(project.layout.projectDirectory.file("compose-stability.conf"))
}
