plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "app.suprnova.core"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests.isIncludeAndroidResources = true }
    // An emulator without KVM needs minutes to install a test APK.
    installation { timeOutInMs = 600_000 }
    // The test APK holds several libraries that each bring these files.
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
    testFixtures { enable = true }
}

room3 { schemaDirectory("$projectDir/schemas") }

dependencies {
    val composeBom = platform(libs.compose.bom)
    // What the other modules see.
    api(composeBom)
    api(libs.compose.runtime)
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.activity.compose)
    api(libs.lifecycle.viewmodel.compose)
    api(libs.lifecycle.runtime.compose)
    api(libs.navigation.compose)
    api(libs.coroutines.android)
    api(libs.slf4j.api)

    // What stays inside core.
    implementation(libs.lifecycle.process)
    implementation(libs.core.ktx)
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    implementation(libs.work.runtime)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.session)
    implementation(libs.media3.ui.compose)
    implementation(libs.media3.ui)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.aboutlibraries.core)

    ksp(libs.room.compiler)
    kspTest(libs.room.compiler)
    kspAndroidTest(libs.room.compiler)

    testFixturesApi(composeBom)
    testFixturesApi(libs.compose.runtime)
    testFixturesApi(libs.compose.ui)
    testFixturesApi(libs.compose.foundation)
    testFixturesApi(libs.compose.ui.test.junit4)
    testFixturesApi(libs.robolectric)
    testFixturesApi(libs.coroutines.core)
    testFixturesImplementation(libs.okhttp)
    testFixturesImplementation(libs.work.runtime)

    testImplementation(libs.bundles.unit.test)
    testImplementation(libs.archunit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.room.testing)
    testImplementation(testFixtures(project(":core")))
    testImplementation(project(":fakeprovider"))
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(libs.bundles.device.test)
    androidTestImplementation(libs.mockwebserver)
    androidTestImplementation(libs.okhttp.tls)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(testFixtures(project(":core")))
    androidTestImplementation(project(":fakeprovider"))
}
