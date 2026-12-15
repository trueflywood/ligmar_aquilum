pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Mirror first: Maven Central rate-limits (429) break cloud CI occasionally.
        maven(url = "https://maven.aliyun.com/repository/central")
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "LigmarAquilum"
include(":app")
