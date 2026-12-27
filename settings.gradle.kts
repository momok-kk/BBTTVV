pluginManagement {
    repositories {
        // 阿里云镜像对部分不存在的构件返回 502（而非 404），Gradle 会因此中止查找：
        // google 镜像只用于 Google/AndroidX 构件；KSP 使用下方 gradle-plugin/public 镜像。
        // CI（海外 runner）可设置 BBTTVV_DISABLE_MAVEN_MIRRORS=true 跳过镜像，直接用官方仓库。
        if (System.getenv("BBTTVV_DISABLE_MAVEN_MIRRORS") != "true") {
            maven("https://maven.aliyun.com/repository/google") {
                content {
                    includeGroupByRegex("com\\.android.*")
                    includeGroupByRegex("com\\.google.*")
                    includeGroupByRegex("androidx.*")
                    excludeGroup("com.google.devtools.ksp")
                }
            }
            maven("https://maven.aliyun.com/repository/gradle-plugin")
            maven("https://maven.aliyun.com/repository/public")
        }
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
        if (System.getenv("BBTTVV_DISABLE_MAVEN_MIRRORS") != "true") {
            maven("https://maven.aliyun.com/repository/google") {
                content {
                    includeGroupByRegex("com\\.android.*")
                    includeGroupByRegex("com\\.google.*")
                    includeGroupByRegex("androidx.*")
                    excludeGroup("com.google.devtools.ksp")
                }
            }
            maven("https://maven.aliyun.com/repository/public")
        }
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://artifact.bytedance.com/repository/releases/") }
    }
}

rootProject.name = "BBTTVV"
include(":app")
include(":baselineprofile")
include(":settings-core")
include(":network-core")
