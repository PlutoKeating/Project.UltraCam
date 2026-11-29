plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.ultracam.app.core.storage"
    compileSdk = 37

    defaultConfig {
        minSdk = 33
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
