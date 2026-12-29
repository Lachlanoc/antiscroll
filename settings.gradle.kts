pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AntiScroll"

include(
    ":app",
    ":core:model",
    ":core:rules",
    ":core:storage",
    ":service:accessibility",
)
