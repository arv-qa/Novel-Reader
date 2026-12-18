plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.arvqa.novelreader.adblock"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
