plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.ultracam.app.core.gallery"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 33
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(libs.json)

    testImplementation(libs.junit)
}
