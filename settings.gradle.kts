pluginManagement {
  // Resolve KSP directly to its published implementation artifact. This avoids
  // relying on the Gradle Plugin Portal marker when the marker lookup is flaky.
  resolutionStrategy {
    eachPlugin {
      if (requested.id.id == "com.google.devtools.ksp") {
        useModule("com.google.devtools.ksp:symbol-processing-gradle-plugin:${requested.version}")
      }
    }
  }

  repositories {
    google()
    // KSP is published to Maven Central; put the mirror first for reliable CI.
    maven {
      url = uri("https://maven-central.storage-download.googleapis.com/maven2")
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven {
      url = uri("https://maven-central.storage-download.googleapis.com/maven2")
    }
    // BlurView is published through JitPack. Keep JitPack ahead of Maven
    // Central so a transient Central 429 cannot block this dependency.
    maven { url = uri("https://jitpack.io") }
    mavenCentral()
  }
}

rootProject.name = "RSS Money Manager"

include(":app")
