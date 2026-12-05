pluginManagement {
  repositories {
    google()
    gradlePluginPortal()
    // Google-hosted Maven Central mirror avoids transient Maven Central 429s.
    maven {
      url = uri("https://maven-central.storage-download.googleapis.com/maven2")
    }
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven {
      url = uri("https://maven-central.storage-download.googleapis.com/maven2")
    }
    mavenCentral()
  }
}

rootProject.name = "RSS Money Manager"

include(":app")
