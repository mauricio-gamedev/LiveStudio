plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.mauriciogamedev.livestudio"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mauriciogamedev.livestudio"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }

    buildTypes {
        debug {
            // Use a unique package for this milestone: CI debug signing keys are ephemeral,
            // so the new APK can coexist with earlier previews without uninstalling them.
            applicationIdSuffix = ".preview.zoomlayers"
            versionNameSuffix = "-preview"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.4")
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.1")
}
