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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Cadrin"

include(":app")
include(":core:model")
include(":core:protocol")
include(":core:design")
include(":core:data")
include(":core:ble")
include(":feature:onboarding")
include(":feature:mirror")
include(":feature:ai")
include(":feature:essentials")
include(":feature:store")
include(":benchmark")
