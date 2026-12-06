// SPDX-License-Identifier: MPL-2.0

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
        gradlePluginPortal {
            content {
                includeModuleByRegex(".*", ".*\\.gradle\\.plugin")
                includeGroup("com.ncorti.ktfmt.gradle")
                includeGroup("org.gradle.kotlin")
            }
        }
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

rootProject.name = "pact"

include(":app")

include(":core:ffi")

include(":core:platform")

include(":core:designsystem")

include(":feature:about")

include(":feature:vault")

if (providers.gradleProperty("pact.exchange").orNull == "true") include(":exchange")
