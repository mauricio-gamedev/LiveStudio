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
        versionCode = 1
        versionName = "0.1.0"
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
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.4")
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.1")
}
