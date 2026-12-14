plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.huskydg.MicOLAN"
    compileSdk {
        version = release(37) { minorApiLevel = 1 } // Compose 1.13 needs 37.1+
    }
    defaultConfig {
        applicationId = "com.huskydg.MicOLAN"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    signingConfigs {
        val ksFile = System.getenv("MV_KEYSTORE_FILE")
        if (!ksFile.isNullOrBlank()) {
            create("release") {
                storeFile = file(ksFile)
                storePassword = System.getenv("MV_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MV_KEY_ALIAS")
                keyPassword = System.getenv("MV_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui:1.13.1")
    implementation("androidx.compose.foundation:foundation:1.13.1")
    implementation("androidx.compose.material3:material3:1.5.0")
}
