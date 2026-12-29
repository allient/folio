import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // What iPad and desktop share but Android has its own version of (the .folio archive reader).
    applyDefaultHierarchyTemplate {
        common {
            group("portable") {
                withJvm()
                group("ios") { withIos() }
            }
        }
    }

    // The desktop app (Mac, Windows).
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

    // Android ships today. The iOS targets stay so commonMain can't drift onto Android-only APIs;
    // Android builds don't compile them. Check with :shared:compileKotlinIosSimulatorArm64.
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    android {
       namespace = "com.allient.folio.shared"
       compileSdk {
           version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 2 }
       }
       minSdk = libs.versions.android.minSdk.get().toInt()
    
       compilerOptions {
           jvmTarget = JvmTarget.JVM_11
       }
       androidResources {
           enable = true
       }
       withHostTest {
           isIncludeAndroidResources = true
       }
       withDeviceTestBuilder {
           sourceSetTreeName = "test"
       }.configure {
           instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
       }
    }
    
    sourceSets {
        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
        }
        iosMain.dependencies {
            implementation(libs.androidx.sqlite.bundled)
        }
        getByName("portableMain").dependencies {
            implementation(libs.zstd.kmp.okio)
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.lucide.icons)
            implementation(libs.haze)
            implementation(libs.haze.blur)
            api(libs.okio)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            // Compose reads the machine's Skia even for colours and shapes.
            implementation(compose.desktop.currentOs)
        }
    }
}

// Compose UI tooling (preview rendering) is a debug-only dependency of androidApp; it must not
// ship in release, where it adds exported PreviewActivity entries to the manifest.