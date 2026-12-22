plugins {
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

val customBuildDir = providers.gradleProperty("monjaro.buildDir").orNull
if (!customBuildDir.isNullOrBlank()) {
    subprojects {
        layout.buildDirectory.set(file("$customBuildDir/${project.name}"))
    }
}
