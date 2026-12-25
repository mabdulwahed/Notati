import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What the Android app and the Windows app have in common. Plain Kotlin, without Android or an interface.
plugins { id("org.jetbrains.kotlin.jvm") }

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_11 } }
java { sourceCompatibility = JavaVersion.VERSION_11; targetCompatibility = JavaVersion.VERSION_11 }

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}
