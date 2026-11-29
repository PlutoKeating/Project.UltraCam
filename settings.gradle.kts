pluginManagement {
    repositories {
        // 国内镜像优先，命中失败时自动回落到官方仓库；两者内容一致。
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/central")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/central")
        google()
        mavenCentral()
    }
}

rootProject.name = "Project.UltraCam"

include(":app")
include(":core:model")
include(":core:style")
include(":core:gallery")
include(":core:camera")
include(":core:render")
include(":core:storage")
include(":core:ui")
include(":feature:capture")
include(":feature:gallery")
include(":feature:settings")
include(":feature:capabilities")
