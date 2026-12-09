plugins {
    id("com.android.application")
}

val stablePreviewKeystorePath = System.getenv("LIVE_STUDIO_KEYSTORE_PATH")
val stablePreviewStorePassword = System.getenv("LIVE_STUDIO_KEYSTORE_PASSWORD")
val stablePreviewKeyAlias = System.getenv("LIVE_STUDIO_KEY_ALIAS")
val stablePreviewKeyPassword = System.getenv("LIVE_STUDIO_KEY_PASSWORD")
val stablePreviewSigningReady = !stablePreviewKeystorePath.isNullOrBlank() &&
    !stablePreviewStorePassword.isNullOrBlank() &&
    !stablePreviewKeyAlias.isNullOrBlank() &&
    !stablePreviewKeyPassword.isNullOrBlank()

android {
    namespace = "io.github.mauriciogamedev.livestudio"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mauriciogamedev.livestudio"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.0"
    }

    signingConfigs {
        if (stablePreviewSigningReady) {
            create("stablePreview") {
                storeFile = file(stablePreviewKeystorePath!!)
                storeType = "PKCS12"
                storePassword = stablePreviewStorePassword
                keyAlias = stablePreviewKeyAlias
                keyPassword = stablePreviewKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // Stable update channel, installed alongside the old 0.5.0 preview.
            applicationIdSuffix = ".preview.fixed"
            versionNameSuffix = "-preview"
            if (stablePreviewSigningReady) {
                signingConfig = signingConfigs.getByName("stablePreview")
            }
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
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.2")
    testImplementation("junit:junit:4.13.2")
}
