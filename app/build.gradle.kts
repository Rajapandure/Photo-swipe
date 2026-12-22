plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.raja.photoswipe"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.raja.photoswipe"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
}
