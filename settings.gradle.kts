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
        mavenCentral()
    }
}

rootProject.name = "AutoLedger"

include(
    ":app",
    ":core:model",
    ":core:database",
    ":core:rules",
    ":feature:capture",
    ":feature:reconcile",
    ":feature:ui"
)
