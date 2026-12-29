plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.aboutlibraries)
}

// -PtestBuild marks a build for testing. -PdeviceTestBuildType=release runs the emulator tests on a build that
// is not debuggable. That build has no R8, so that the tests find the classes, and it has the local debug key.
val testBuild = providers.gradleProperty("testBuild").isPresent
val deviceTestBuildType = providers.gradleProperty("deviceTestBuildType").getOrElse("debug")

android {
    namespace = "app.suprnova"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "app.suprnova"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        if (testBuild) versionNameSuffix = "-test"
        testInstrumentationRunner = "app.suprnova.SuprnovaTestRunner"
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
    }
    testBuildType = deviceTestBuildType
    buildTypes {
        debug { isPseudoLocalesEnabled = true }
        release {
            val forDeviceTests = deviceTestBuildType == "release"
            isMinifyEnabled = !forDeviceTests
            isShrinkResources = !forDeviceTests
            if (forDeviceTests) signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
    testOptions { unitTests.isIncludeAndroidResources = true }
    // An emulator without KVM needs minutes to install a test APK.
    installation { timeOutInMs = 600_000 }
    // -PnewApiOnly is the check of the build workflow: calls that Android 8 does not have, in app and its
    // modules. Without it lint is unchanged, also for the fatal checks of a release build.
    if (providers.gradleProperty("newApiOnly").isPresent) lint {
        checkOnly += "NewApi"
        checkDependencies = true
    }
}

aboutLibraries { offlineMode = true }

dependencies {
    implementation(project(":core"))
    implementation(project(":tv"))
    implementation(project(":tablet"))
    implementation(libs.work.runtime)

    testImplementation(libs.bundles.unit.test)
    testImplementation(testFixtures(project(":core")))
    testImplementation(project(":fakeprovider"))
    // For the start test, which opens the database with Android's SQLite.
    testImplementation(libs.room.runtime)
    testImplementation(libs.media3.exoplayer)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(libs.bundles.device.test)
    androidTestImplementation(libs.aboutlibraries.core)
    androidTestImplementation(libs.okhttp)
    // For the first join, which closes the player and the database as the end of the process would.
    androidTestImplementation(libs.media3.exoplayer)
    androidTestImplementation(libs.room.runtime)
    androidTestImplementation(testFixtures(project(":core")))
    androidTestImplementation(project(":fakeprovider"))
}
