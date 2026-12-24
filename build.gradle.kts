// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    id("com.android.application") apply false version "9.1.1"
    id("com.android.library") apply false version "9.1.1"
    id("com.google.devtools.ksp") apply false version "2.3.5"
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}