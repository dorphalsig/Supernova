plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "app.suprnova.tablet"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests.isIncludeAndroidResources = true }
    // The language en-XA of the tests, which makes every text longer and marks text that stands in the code.
    buildTypes { debug { isPseudoLocalesEnabled = true } }
    // An emulator without KVM needs minutes to install a test APK.
    installation { timeOutInMs = 600_000 }
    // The test APK holds several libraries that each bring these files.
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
}

dependencies {
    implementation(project(":core"))
    api(libs.compose.material3)

    testImplementation(libs.bundles.unit.test)
    testImplementation(testFixtures(project(":core")))
    testImplementation(project(":fakeprovider"))
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(libs.bundles.device.test)
    androidTestImplementation(testFixtures(project(":core")))
    androidTestImplementation(project(":fakeprovider"))
}
