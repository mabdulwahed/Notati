import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val composeVersion = "1.13.0"
val skikoVersion = "0.156.1" // the one that this Compose is made with
val system = System.getProperty("os.name").lowercase().let { if ("win" in it) "windows" else if ("mac" in it) "macos" else "linux" }
val chip = if (System.getProperty("os.arch") in listOf("aarch64", "arm64")) "arm64" else "x64"

dependencies {
    implementation(project(":shared"))
    implementation("org.jetbrains.compose.ui:ui:$composeVersion")
    implementation("org.jetbrains.compose.foundation:foundation:$composeVersion")
    implementation("org.jetbrains.skiko:skiko-awt-runtime-$system-$chip:$skikoVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("androidx.sqlite:sqlite-bundled-jvm:2.6.2")
    implementation("net.java.dev.jna:jna:5.17.0") // to colour the bar of the window
    implementation("com.ibm.icu:icu4j:78.1") // names in the same order as on the phone
    testImplementation(testFixtures(project(":shared")))
    testImplementation("junit:junit:4.13.2")
}

kotlin { jvmToolchain(21) }

// The icons, fonts and words are those of the Android app.
tasks.processResources {
    from("../app/src/main/res/drawable") { include("ic_*.xml"); exclude("ic_launcher*"); into("drawable") }
    from("../app/src/main/res/font") { into("font") }
    from("../app/src/main/res/raw/font_licences.txt")
    from("../app/src/main/res/values/strings.xml") { rename { "ar.xml" }; into("words") }
    from("../app/src/main/res/values-en/strings.xml") { rename { "en.xml" }; into("words") }
}

tasks.test {
    systemProperty("java.awt.headless", "true")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

extensions.configure<org.jetbrains.compose.ComposeExtension> {
    extensions.configure<org.jetbrains.compose.desktop.DesktopExtension> {
        application {
            mainClass = "io.github.mabdulwahed.notati.desktop.MainKt"
            nativeDistributions {
                targetFormats(TargetFormat.Exe)
                packageName = "Notati"
                packageVersion = "0.4.0"
                description = "Notati"
                vendor = "Notati"
                modules("jdk.unsupported", "jdk.accessibility", "jdk.localedata", "java.logging", "java.naming", "jdk.crypto.ec", "jdk.crypto.mscapi") // the third knows the Arabic names of days and months
                windows {
                    iconFile = file("icon/notati.ico")
                    menu = true
                    shortcut = true
                    perUserInstall = true
                    upgradeUuid = "5b0c6c0e-6b9f-4b52-9a37-3f0d7c1b8e21" // never changes, or an update installs beside the old one
                }
            }
        }
    }
}
