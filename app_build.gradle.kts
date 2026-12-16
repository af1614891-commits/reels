plugins {
    id("com.android.application")
}

android {
    namespace = "com.ahmed.reelscutterstudio"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ahmed.reelscutterstudio"
        minSdk = 26
        targetSdk = 34
        versionCode = 15
        versionName = "15.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Zero external libraries: 100% pure Android SDK for ~1.5-2.5 MB APK & instant builds
}
