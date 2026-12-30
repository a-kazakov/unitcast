pluginManagement {
    includeBuild("build-logic")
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
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "unitcast"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":architecture-tests")
include(":cli")
include(":converter")
include(":corpus")
include(":engine")
include(":evaluator")
include(":language:english")
include(":parser:core")
include(":parser:rules")
include(":rates")
include(":units")
