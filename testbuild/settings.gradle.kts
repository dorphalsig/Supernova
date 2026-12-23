pluginManagement { repositories { google(); maven("https://repo.maven.apache.org/maven2"); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); maven("https://repo.maven.apache.org/maven2"); mavenCentral() } }
rootProject.name = "suprnova-test"
include(":probe", ":app")
