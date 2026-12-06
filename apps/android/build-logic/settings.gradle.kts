// SPDX-License-Identifier: MPL-2.0

pluginManagement {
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
        gradlePluginPortal {
            content {
                includeModuleByRegex(".*", ".*\\.gradle\\.plugin")
                includeGroup("com.ncorti.ktfmt.gradle")
                includeGroup("org.gradle.kotlin")
            }
        }
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"

include(":convention")
