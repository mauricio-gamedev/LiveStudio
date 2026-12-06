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
        versionCode = 4
        versionName = "0.4.0"
    }

    buildTypes {
        debug {
            // CI debug signing keys are ephemeral; isolate this preview so earlier installs
            // and their local scene documents remain untouched.
            applicationIdSuffix = ".preview.composite"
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
