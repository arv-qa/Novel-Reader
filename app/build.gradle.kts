plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

android {
    namespace = "com.arvqa.novelreader"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.arvqa.novelreader"
        minSdk = 29
        targetSdk = 36
        versionCode = 19
        versionName = "6.2.0"
    }

    signingConfigs {
        // CI sets these on a version tag from repository secrets (see .github/workflows/build.yml).
        create("release") {
            System.getenv("RELEASE_KEYSTORE")?.let { storeFile = file(it) }
            storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
            keyAlias = "novelreader"
            keyPassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Without the release key (the manual check build), sign with the debug key,
            // so the APK to try is the same shrunk build that ships.
            signingConfig = signingConfigs.getByName(if (System.getenv("RELEASE_KEYSTORE") != null) "release" else "debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Readium, the EPUB engine, needs it.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Unit tests run without Android, and Readium's themes ask it for colours as they load.
        unitTests.isReturnDefaultValues = true
        // OpenBookTest shows a screen.
        unitTests.isIncludeAndroidResources = true
    }
}

// Exported schemas are checked in, so later versions can AutoMigrate from them.
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":adblock"))
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.webkit)
    implementation(libs.jsoup)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.fragment)
    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
