pluginManagement {
    repositories {
        google()
        // Google 托管的 Maven Central 全量镜像：GitHub Actions runner 出口 IP 会被
        // repo.maven.apache.org 以 429 限流，导致依赖锁状态整批解析失败，镜像先行规避。
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // 同上：Maven Central 镜像先行，mavenCentral 作为兜底。
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}

rootProject.name = "TVBox"
include(":app")

