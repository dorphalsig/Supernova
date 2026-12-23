plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
tasks.test {
    maxHeapSize = "192m"
    System.getProperty("provider")?.let { systemProperty("provider", it) }
    providers.gradleProperty("provider").orNull?.let { systemProperty("provider", it) }
}
dependencies {
    api("com.squareup.okhttp3:okhttp:5.5.1")
    api("androidx.sqlite:sqlite-bundled:2.7.1")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
}
