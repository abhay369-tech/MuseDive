plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.abhay.musedive"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.abhay.musedive"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "0.3-phase1-v3"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { }
