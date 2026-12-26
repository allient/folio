import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// Folio for Mac and Windows: opens Folio files and shows the notes. See docs/roadmap/desktop-app.md.
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":shared"))
    implementation(project(":link"))
    implementation(libs.jmdns)
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.compose.components.resources)
    implementation(libs.lucide.icons)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jna.platform)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(compose.desktop.uiTestJUnit4)
}

// The release's log is all that is left of a test that fails there: it needs the whole trace.
tasks.withType<Test>().configureEach { testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }

compose.resources { packageOfResClass = "com.allient.folio.desktop.resources" }

compose.desktop {
    application {
        mainClass = "com.allient.folio.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Exe)
            packageName = "Folio"
            // The release workflow passes the version of the tag.
            packageVersion = (findProperty("desktopVersion") as String?) ?: "1.0.0"
            description = "Folio: shows your handwritten notes on the computer"
            vendor = "Allient"
            // What suggestRuntimeModules finds; the installed app has only these parts of Java.
            modules("java.instrument", "jdk.unsupported")
            macOS {
                bundleID = "com.allient.folio.desktop"
                iconFile = file("icons/Folio.icns")
                // macOS asks before an app may look for devices on the network, and shows this reason.
                infoPlist { extraKeysRawXml = """
                    <key>NSLocalNetworkUsageDescription</key><string>Folio looks for your tablet on this network to get your notes.</string>
                    <key>NSBonjourServices</key><array><string>_folio._tcp</string></array>
                """ }
            }
            windows {
                iconFile = file("icons/Folio.ico")
                menu = true
                // Never change it: Windows uses it to replace an installed version.
                upgradeUuid = "4cf015ea-50c1-4fff-a199-a68dbda424ec"
            }
            for (extension in listOf("folio", "knotes")) fileAssociation("application/vnd.folio.archive+zip", extension, "Folio notes")
        }
    }
}

// Frame times of heavy pages on this computer's GPU, in a window: ./gradlew :desktopApp:measureFrames
tasks.register<JavaExec>("measureFrames") {
    mainClass = "com.allient.folio.desktop.MeasureFramesKt"
    classpath = sourceSets["test"].runtimeClasspath
}

// Writes a library with one of everything to build/sample, to try the app with.
tasks.register<JavaExec>("sampleLibrary") {
    mainClass = "com.allient.folio.desktop.SampleLibraryKt"
    classpath = sourceSets["test"].runtimeClasspath
    args(layout.buildDirectory.file("sample/Sample.folio").get().asFile.path)
}

// Lists the tablets found on this network for ten seconds.
tasks.register<JavaExec>("findTablets") {
    mainClass = "com.allient.folio.desktop.FindTabletsKt"
    classpath = sourceSets["test"].runtimeClasspath
}
