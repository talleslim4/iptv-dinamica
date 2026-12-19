plugins {
    id("com.android.application")
}

android {
    namespace = "app.tvtiles.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.tvtiles.launcher"
        minSdk = 19
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
