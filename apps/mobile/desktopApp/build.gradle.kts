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
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.compose.components.resources)
    implementation(libs.lucide.icons)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(compose.desktop.uiTestJUnit4)
}

compose.resources { packageOfResClass = "com.allient.folio.desktop.resources" }

compose.desktop {
    application {
        mainClass = "com.allient.folio.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "Folio"
            packageVersion = "1.0.0"
            macOS { bundleID = "com.allient.folio.desktop" }
        }
    }
}

// Frame times of heavy pages on this computer's GPU, in a window: ./gradlew :desktopApp:measureFrames
tasks.register<JavaExec>("measureFrames") {
    mainClass = "com.allient.folio.desktop.MeasureFramesKt"
    classpath = sourceSets["test"].runtimeClasspath
}
