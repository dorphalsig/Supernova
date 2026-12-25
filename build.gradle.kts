plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // Also sets the Kotlin version of the Kotlin support that is built into the Android Gradle plugin.
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.aboutlibraries) apply false
}

// -Probolectric.repo=<Maven URL> for machines that cannot reach Maven Central.
subprojects {
    val repo = providers.gradleProperty("robolectric.repo").orNull
    tasks.withType<Test>().configureEach {
        repo?.let { systemProperty("robolectric.dependency.repo.url", it) }
    }
}

// The shared test helpers bring Robolectric. On a device, Espresso would take its stand-in for the main thread and fail.
subprojects {
    configurations.matching { it.name.endsWith("AndroidTestRuntimeClasspath") }.configureEach { exclude(group = "org.robolectric") }
}
