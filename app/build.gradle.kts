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
    }

    // Release signing comes from the GitHub Actions secrets (see release.yml). Without them the release build is simply unsigned.
    val ks = System.getenv("LIBRO_KEYSTORE")
    signingConfigs {
        if (ks != null) create("upload") {
            storeFile = file(ks)
            storePassword = System.getenv("LIBRO_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("LIBRO_KEY_ALIAS")
            keyPassword = System.getenv("LIBRO_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (ks != null) signingConfig = signingConfigs.getByName("upload")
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
    // Ads (AdMob) + the EU consent form (UMP).
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")
    // Only used to peek at the PDF text and decide if a book is Arabic/Hebrew (right-to-left).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
