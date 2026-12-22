plugins {
    id("com.android.application")
}

android {
    namespace = "app.tvtiles.iptv"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.tvtiles.iptv"
        minSdk = 19
        targetSdk = 36
        versionCode = 26
        versionName = "1.8.17"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    defaultConfig {
        // A TV é ARMv7: não carrega as libs nativas de outros processadores (APK menor).
        ndk {
            abiFilters += "armeabi-v7a"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // TLS 1.2/1.3 com AES-GCM no Android 4.4 (o OpenSSL do sistema não tem GCM; GitHub exige).
    implementation("org.conscrypt:conscrypt-android:2.5.3")
}
