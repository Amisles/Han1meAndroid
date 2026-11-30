pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // 本地托管的 sherpa-onnx AAR：库模块不接受 files(...aar) 形式的本地文件依赖，只能走仓库坐标。
        // maven/ 下的 aar 不入库（见 .gitignore），模型缺失时 :data 退回占位实现，见 data/build.gradle.kts
        maven { url = uri("$rootDir/maven") }
    }
}

rootProject.name = "hanime"
include(":app")
include(":core:common")
include(":core:ui")
include(":data")
include(":domain:model")
include(":feature-home")
include(":feature-search")
include(":feature-detail")
include(":feature-download")
include(":feature-profile")
include(":feature-settings")
include(":feature-comic")
include(":baselineprofile")
include(":konsist-test")
 