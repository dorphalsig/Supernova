plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "io.github.dorphalsig.suprnova.testbuild"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "io.github.dorphalsig.suprnova.testbuild"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
    // The key of the test app is not in the repository. Without it, the build uses the local debug key.
    val testKey = providers.gradleProperty("testKeystore").orNull
    signingConfigs {
        if (testKey != null) create("test") {
            storeFile = file(testKey); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }
    buildTypes {
        // Speed is measured, so the APK for the TV is not debuggable.
        release { signingConfig = signingConfigs.getByName(if (testKey != null) "test" else "debug") }
    }
    // For runs behind a proxy that re-signs HTTPS: -PtestCa=<folder> with a manifest and resources that
    // trust its certificate. It reaches only the debug build, never the APK for a TV, and is not in the repository.
    providers.gradleProperty("testCa").orNull?.let { dir ->
        sourceSets.getByName("debug") {
            manifest.srcFile("$dir/AndroidManifest.xml")
            res.srcDir("$dir/res")
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(project(":probe"))
    implementation("com.jakewharton.timber:timber:5.0.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.2")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
