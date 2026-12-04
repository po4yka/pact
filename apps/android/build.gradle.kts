// SPDX-License-Identifier: MPL-2.0

plugins {
    base
    id("pact.ktfmt")
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.roborazzi) apply false
}

val buildLogic: IncludedBuild = gradle.includedBuild("build-logic")

tasks.named("check") { dependsOn(buildLogic.task(":convention:check")) }

if (providers.gradleProperty("pact.detekt").map(String::toBoolean).getOrElse(false)) {
    apply(plugin = "pact.detekt")
}

if (providers.gradleProperty("pact.ktfmt").map(String::toBoolean).getOrElse(false)) {
    tasks.named("ktfmtCheck") { dependsOn(buildLogic.task(":convention:ktfmtCheck")) }
    tasks.named("ktfmtFormat") { dependsOn(buildLogic.task(":convention:ktfmtFormat")) }
}
