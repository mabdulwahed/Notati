import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What the Android app and the Windows app have in common: a note's text, the notes and folders, and how they are kept. No Android, and no screens.
plugins {
    `java-test-fixtures`
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_11 } }
java { sourceCompatibility = JavaVersion.VERSION_11; targetCompatibility = JavaVersion.VERSION_11 }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // Each app brings its own version of Compose, and only Android's has Room.
    compileOnly("androidx.compose.runtime:runtime:1.13.0")
    compileOnly("androidx.room:room-common:2.8.5")
    testImplementation("androidx.compose.runtime:runtime:1.13.0")
    testFixturesImplementation("androidx.compose.runtime:runtime:1.13.0")
    testImplementation("junit:junit:4.13.2")
}
