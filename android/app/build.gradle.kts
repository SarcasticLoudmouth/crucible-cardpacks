plugins {
    id("com.android.application")
}

android {
    namespace = "com.crucible.adventures"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.crucible.adventures"
        minSdk = 24
        targetSdk = 35
        versionCode = 36
        versionName = "2.0"
    }

    // Release builds are signed with the key given in environment variables (the GitHub workflow takes it from the
    // repository secrets ANDROID_KEYSTORE_B64 / ANDROID_KEYSTORE_PASSWORD). Without them, the debug key is used.
    val ksFile = System.getenv("ANDROID_KEYSTORE_FILE")
    signingConfigs {
        if (ksFile != null && file(ksFile).exists()) {
            create("shared") {
                storeFile = file(ksFile)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "crucible"
                keyPassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("shared") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
