plugins {
    id("com.android.application")
}

// Version and signing are injected by the release workflow (see ../.github/workflows/release.yml);
// local builds fall back to the defaults / debug key.
val appVersionName = (findProperty("versionName") as String?) ?: "0.1.0"
val appVersionCode = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val releaseKeystore = System.getenv("KEYSTORE_FILE")?.let { file(it) }

android {
    namespace = "app.hermesconduit.vehicle"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.hermesconduit.vehicle"
        minSdk = 26
        targetSdk = 29
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (releaseKeystore != null && releaseKeystore.exists()) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        // Head-unit sideload app: targetSdk 29 is deliberate (Q91 runs Android 8.1); lintVital
        // for release builds otherwise fails on the Google Play target-SDK bump.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
