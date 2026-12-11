pluginManagement {
    repositories {
        google()
        // Google-hosted mirror of Maven Central avoids transient Central rate limits in CI.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Keep this before Maven Central so dependencies and their POMs resolve via the mirror first.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}
rootProject.name = "Dhikri"
include(":app")
