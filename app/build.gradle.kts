plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.ehssan.libro"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.ehssan.libro"
        minSdk = 29
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Unpacks the downloaded .tar.bz2 voice packs.
    implementation("org.apache.commons:commons-compress:1.26.2")
    // Only used to peek at the PDF text and decide if a book is Arabic/Hebrew (right-to-left).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
