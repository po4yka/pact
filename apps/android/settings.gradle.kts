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
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            name = "MavenCentralMirror"
            allowInsecureContinueWhenDisabled = true
            content {
                excludeGroup("org.gradle.kotlin.kotlin-dsl")
                excludeGroup("org.gradle.kotlin")
                excludeGroup("com.ncorti.ktfmt.gradle")
            }
        }
        mavenCentral {
            content {
                excludeGroup("org.gradle.kotlin.kotlin-dsl")
                excludeGroup("org.gradle.kotlin")
                excludeGroup("com.ncorti.ktfmt.gradle")
            }
        }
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
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            name = "MavenCentralMirror"
            allowInsecureContinueWhenDisabled = true
        }
        mavenCentral()
    }
}

rootProject.name = "pact"

include(":app")

include(":benchmark")

include(":core:ffi")

include(":core:ffi:bindings")

include(":core:platform")

include(":core:designsystem")

include(":feature:about")

include(":feature:request")

include(":feature:vault")

if (providers.gradleProperty("pact.exchange").orNull == "true") {
    include(":exchange")
    include(":exchange:bindings")
}
