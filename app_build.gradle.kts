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
        versionCode = 17
        versionName = "16.0.0"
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
    // Zero external libraries: 100% pure Android SDK + embedded Arabic TTF fonts (~1.6 MB APK)
}
