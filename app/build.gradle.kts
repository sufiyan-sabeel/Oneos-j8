plugins {
    id("com.android.application")
}

android {
    namespace = "com.oneos.j8.diagnostic"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.oneos.j8.diagnostic"
        // 29 = Android 10, the J8's own level. The app must install on the
        // device it diagnoses, so minSdk is the target device, not a modern
        // floor.
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            // Renamed so the artifact is unambiguous in CI.
            applicationIdSuffix = ""
        }
        release {
            isMinifyEnabled = false
            // Signing is configured from environment variables when CI provides
            // a keystore; otherwise the release APK stays unsigned and CI says
            // so instead of shipping an unverifiable file.
            signingConfig = if (System.getenv("ONEOS_KEYSTORE_FILE") != null) {
                signingConfigs.create("ci") {
                    storeFile = file(System.getenv("ONEOS_KEYSTORE_FILE"))
                    storePassword = System.getenv("ONEOS_KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("ONEOS_KEY_ALIAS")
                    keyPassword = System.getenv("ONEOS_KEY_PASSWORD")
                }
            } else {
                null
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        // AGP 8 does not generate BuildConfig unless this is on. The app reads
        // BuildConfig.VERSION_NAME and APPLICATION_ID in the report header.
        buildConfig = true
    }

    // The APK carries no native code, so it is architecture-independent and
    // runs on the J8's armeabi-v7a userspace as well as on arm64 phones.
    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

dependencies {
    // Intentionally empty. See the root build file.
}
