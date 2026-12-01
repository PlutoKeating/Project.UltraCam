plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ultracam.app.feature.capture"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        screenshotTests.create("screenshotTest") {
            engineVersion = libs.versions.screenshot.get()
            targetVariants.add("debug")
            // AGP 9.5.3 不把 screenshot variant 的 linked R.jar 放进 layoutlib 运行时；
            // 缺少依赖库的 R$id 会让 ComposeViewAdapter 在渲染前初始化失败。
            val linkedRClassJar = layout.buildDirectory.file(
                "intermediates/compile_and_runtime_r_class_jar/debugScreenshotTest/" +
                    "processDebugScreenshotTestResources/R.jar",
            )
            dependencies {
                runtimeOnly(files(linkedRClassJar))
                implementation(libs.compose.ui.tooling)
                implementation(libs.screenshot.validation.api)
            }
        }
    }

    // R.jar 由资源处理任务生成；测试运行时才读取它，因此显式排序，避免干净构建时文件尚未生成。
    tasks.configureEach {
        if (
            (name.startsWith("test") || name.startsWith("update")) &&
            name.endsWith("ScreenshotTestDefaultTestSuite")
        ) {
            dependsOn("processDebugScreenshotTestResources")
        }
    }
}

dependencies {
    implementation(project(":core:camera"))
    implementation(project(":core:render"))
    implementation(project(":core:storage"))
    implementation(project(":core:style"))
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(project(":core:gallery"))

    implementation(libs.camera.view)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.junit4.accessibility)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
}
