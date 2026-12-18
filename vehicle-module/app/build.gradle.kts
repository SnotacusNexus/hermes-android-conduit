plugins {
    id("com.android.application")
}

android {
    namespace = "app.hermesconduit.vehicle"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.hermesconduit.vehicle"
        minSdk = 26
        targetSdk = 29
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
