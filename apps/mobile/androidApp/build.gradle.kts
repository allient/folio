import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

// Firebase (Google Analytics, Crashlytics). google-services.json comes from the Firebase console and
// is git-ignored; the plugins apply only when it is present, so builds without it still work and
// Firebase stays inactive. Crashlytics uploads the R8 mapping file with release builds.
val googleServices = file("google-services.json")
if (googleServices.exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
    // Dev builds (com.allient.folio.dev) never ship: no Firebase config is generated for them, so
    // Analytics and Crashlytics stay off and testing never reaches the real statistics.
    tasks.matching { it.name == "processDebugGoogleServices" }.configureEach { enabled = false }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}
dependencies {
    implementation(project(":link"))
    // Calendars from outside (CalDAV): Android's own client cannot send PROPFIND. An older one is there anyway, through other libraries.
    // Kept at 4.x: 5.x for Android reads its list of domains from the app, so CalDavTest (the password stays with its server) cannot run here.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // The dates of a repeating event (RFC 5545).
    implementation("org.dmfs:lib-recur:0.17.1")
    testImplementation(libs.kotlin.testJunit)
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Handwriting to text (lasso → Convert to text). Language models download on first use.
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
    // On-device: tells which language a converted text is in, so the matching handwriting model reads it.
    implementation("com.google.mlkit:language-id:17.0.6")
    // The reader's Translate: on the device, a language's model (about 30 MB) is downloaded when the person asks.
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("io.legere:pdfiumandroid:2.0.3")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.readium.kotlin-toolkit:readium-shared:3.4.0")
    implementation("org.readium.kotlin-toolkit:readium-streamer:3.4.0")
    implementation("org.readium.kotlin-toolkit:readium-navigator:3.4.0")
    implementation("androidx.fragment:fragment-ktx:1.9.2")
    // Live board: inject the saved board into the Excalidraw page before its scripts run.
    implementation("androidx.webkit:webkit:1.18.0")
    implementation(libs.androidx.appcompat)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    implementation(project(":shared"))
    implementation(project(":spatial"))
    implementation("androidx.exifinterface:exifinterface:1.5.0-beta03")
    implementation("androidx.ink:ink-authoring:1.1.0-alpha14")
    implementation("androidx.ink:ink-brush:1.1.0-alpha14")
    implementation("androidx.ink:ink-strokes:1.1.0-alpha14")
    implementation("androidx.ink:ink-rendering:1.1.0-alpha14")
    implementation("com.github.luben:zstd-jni:1.6.0-3@aar")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Scan paper: the scanner's screens live in Google Play services; no camera permission of our own.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // A recording to text on the device (Android 12 and later; its speech model downloads on first use).
    implementation("com.google.mlkit:genai-speech-recognition:1.0.0-beta1")
    // Google Play in-app updates (talks to the Play Store app over IPC; no network permission).
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    // Native crashes (the render thread, Pdfium, Ink) reach Crashlytics with the screen and window keys.
    implementation(libs.firebase.crashlytics.ndk)
    // Already on the classpath through WorkManager/Compose; declared because backups observe app background.
    implementation("androidx.lifecycle:lifecycle-process:2.12.0-rc01")

    implementation(libs.androidx.activity.compose)
    // Compose 1.13 brings 1.1.0, which closes the app when a menu or dialog goes away during a Back gesture (BackGestureTest).
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.core.ktx)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.lucide.icons)

    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)
}

// Upload key for Google Play. Locally from apps/mobile/keystore.properties (git-ignored),
// in CI from FOLIO_UPLOAD_* environment variables. Without either, release stays unsigned.
val uploadKey = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun uploadSetting(key: String, env: String): String? = uploadKey.getProperty(key) ?: System.getenv(env)

android {
    // The web app of Show in a browser, one file made by packages/viewer.
    sourceSets["main"].assets.srcDir("../../../packages/viewer/built")
    namespace = "com.allient.folio"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 2 }
    }

    // Per-app language (Android 13+): AGP builds the locale list from the res/values-<language> folders and
    // res/resources.properties (default English). Languages are listed in shared AppLanguages.
    androidResources { generateLocaleConfig = true }
    // Every install carries all languages: Preferences → Language can pick one the device isn't set to, and Play's
    // per-language splits would leave it without its strings.
    bundle { language { enableSplit = false } }

    defaultConfig {
        applicationId = "com.allient.folio"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // fastlane passes -PversionCode (next code on Play) and -PversionName.
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 67
        versionName = (findProperty("versionName") as String?) ?: "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    signingConfigs {
        val storeFile = uploadSetting("storeFile", "FOLIO_UPLOAD_KEYSTORE")
        if (storeFile != null) {
            create("upload") {
                this.storeFile = rootProject.file(storeFile)
                storePassword = uploadSetting("storePassword", "FOLIO_UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = uploadSetting("keyAlias", "FOLIO_UPLOAD_KEY_ALIAS")
                keyPassword = uploadSetting("keyPassword", "FOLIO_UPLOAD_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        // Debug builds install next to the store app: own ID, name "Folio Dev" (src/debug/res).
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            signingConfig = signingConfigs.findByName("upload")
            // R8: smaller download and faster startup. Keep rules for JNI/reflective libraries are in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}
