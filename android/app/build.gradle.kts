plugins {
    id("com.android.application")
}

// Assinatura fixa (segredo do GitHub Actions) para os APKs novos atualizarem os antigos.
val keystoreArquivo = System.getenv("ANDROID_KEYSTORE_FILE")

android {
    namespace = "app.tvtiles.iptv"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.tvtiles.iptv"
        minSdk = 19
        targetSdk = 36
        versionCode = 56
        versionName = "1.18.1"
    }

    signingConfigs {
        if (!keystoreArquivo.isNullOrBlank() && file(keystoreArquivo).exists()) {
            create("release") {
                storeFile = file(keystoreArquivo)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (signingConfigs.findByName("release") != null)
                signingConfigs.getByName("release") else signingConfigs.getByName("debug")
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

    // ExoPlayer/Media3: usado SÓ no caminho potente (API 23+, ver PlayerExoActivity).
    // A lib pede API 21; o app é minSdk 19, então o manifesto usa tools:overrideLibrary.
    // No Android 4.4 estas classes nunca são carregadas (o despacho fica no MediaPlayer).
    // Sem media3-ui: o player é anexado ao SurfaceView próprio via setVideoSurfaceView.
    implementation("androidx.media3:media3-exoplayer:1.10.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.10.0")
}
