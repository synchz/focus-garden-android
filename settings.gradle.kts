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

rootProject.name = "focus-garden"

include(":app")
include(":feature:focus")
include(":feature:garden")
include(":feature:history")
include(":core:domain")
include(":core:data")
