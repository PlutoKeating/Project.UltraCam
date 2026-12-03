plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val signingEnv = listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith { providers.environmentVariable("ULTRACAM_$it").orNull }
val missingSigningEnv = signingEnv.filterValues { it.isNullOrBlank() }.keys.map { "ULTRACAM_$it" }
val checkReleaseSigningEnv by tasks.registering {
    val missing = missingSigningEnv
    doLast {
        check(missing.isEmpty()) { "Missing Release signing configuration: ${missing.joinToString()}" }
    }
}

android {
    namespace = "com.ultracam.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.ultracam.app"
        minSdk = 33
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables.useSupportLibrary = true
    }

    if (missingSigningEnv.isEmpty()) {
        signingConfigs.create("release") {
            storeFile = file(signingEnv.getValue("KEYSTORE_FILE")!!)
            storeType = "PKCS12"
            storePassword = signingEnv.getValue("KEYSTORE_PASSWORD")
            keyAlias = signingEnv.getValue("KEY_ALIAS")
            keyPassword = signingEnv.getValue("KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    val output = variant.outputs.single()
    val checkReleaseSource by tasks.registering(Exec::class) {
        dependsOn(checkReleaseSigningEnv)
        workingDir(rootDir)
        val hasOverride = listOf("android.injected.version.code", "android.injected.version.name").any {
            providers.gradleProperty(it).isPresent
        }
        doFirst {
            check(!hasOverride) { "Release signing does not accept injected version overrides" }
        }
        commandLine("tools/release/check_release_source.sh", output.versionName.get(), output.versionCode.get())
    }
    tasks.matching { it.name in setOf("packageRelease", "signReleaseBundle", "packageReleaseUniversalApk") }.configureEach {
        dependsOn(checkReleaseSource)
    }
}

dependencies {
    implementation(project(":core:camera"))
    implementation(project(":core:render"))
    implementation(project(":core:storage"))
    implementation(project(":core:style"))
    implementation(project(":core:ui"))
    implementation(project(":feature:capture"))
    implementation(project(":feature:gallery"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:capabilities"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(project(":core:gallery"))
    androidTestImplementation(libs.kotlinx.coroutines.android)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.junit4.accessibility)
    debugImplementation(libs.compose.ui.test.manifest)
}
