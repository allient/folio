import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// How the tablet and the computer talk to each other. Plain Java APIs only, so the Android and the desktop app run the same code.
plugins { alias(libs.plugins.kotlinJvm) }

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_11 } }
java { sourceCompatibility = JavaVersion.VERSION_11; targetCompatibility = JavaVersion.VERSION_11 }

dependencies { testImplementation(libs.kotlin.testJunit) }
